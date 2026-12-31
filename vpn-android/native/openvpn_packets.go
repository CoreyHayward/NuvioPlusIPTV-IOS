//go:build android || linux || ios

package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"net"
	"os"
	"runtime"
	"sync/atomic"

	"golang.org/x/sys/unix"
	"golang.zx2c4.com/wireguard/tun"
	"nuvio-vpn-http/internal/netstack"
)

// The OpenVPN core treats one end of a datagram socketpair as its TUN fd.
// The other end exchanges IP packets with the same private IP stack used for
// playback. No Android VPN interface, system routes, or direct dialer are involved.
type packetLink struct {
	device                                tun.Device
	socket                                net.Conn
	readDone                              chan struct{}
	buffers                               packetBufferDetails
	mtu                                   int
	rxPackets, txPackets                  atomic.Int64
	rxBytes, txBytes                      atomic.Int64
	readErrors, writeErrors, injectErrors atomic.Int64
}

// A 256 KiB local queue can absorb short scheduling bursts without changing MTU,
// encryption or the external OpenVPN socket. Do not change system-wide settings.
const openVPNPacketBuffer = 256 * 1024

// iOS uses Darwin's tiny 2/4 KiB UNIX datagram defaults. Do not change the
// Android/Linux implementation; the packet loss fix was validated on iPhone.
const iosOpenVPNPacketDiagnostics = runtime.GOOS == "ios"

type packetBufferDetails struct {
	before, after [4]int // Go send/receive, OpenVPN send/receive
	tuneErrors    int
}

func packetSocketBuffers(pair [2]int) (sizes [4]int) {
	for i, fd := range pair {
		for j, opt := range []int{unix.SO_SNDBUF, unix.SO_RCVBUF} {
			n, err := unix.GetsockoptInt(fd, unix.SOL_SOCKET, opt)
			if err != nil {
				n = -1
			}
			sizes[2*i+j] = n
		}
	}
	return
}

func configurePacketBuffers(pair [2]int) packetBufferDetails {
	result := packetBufferDetails{before: packetSocketBuffers(pair)}
	for _, fd := range pair {
		for _, opt := range []int{unix.SO_SNDBUF, unix.SO_RCVBUF} {
			if err := unix.SetsockoptInt(fd, unix.SOL_SOCKET, opt, openVPNPacketBuffer); err != nil {
				result.tuneErrors++
			}
		}
	}
	result.after = packetSocketBuffers(pair)
	return result
}

func (t *httpTunnel) packetReport() string {
	t.mu.Lock()
	link, _ := t.packetLink.(*packetLink)
	t.mu.Unlock()
	if link == nil {
		return ""
	}
	p := link.buffers
	return fmt.Sprintf("OpenVPN packet bridge · MTU %d\nSocket send/receive bytes (Go, core): %v → %v · setting errors %d\nReceived %d packets (%d bytes), sent %d (%d bytes)\nBridge read/write/inject errors %d/%d/%d",
		link.mtu, p.before, p.after, p.tuneErrors,
		link.rxPackets.Load(), link.rxBytes.Load(), link.txPackets.Load(), link.txBytes.Load(),
		link.readErrors.Load(), link.writeErrors.Load(), link.injectErrors.Load())
}

func (p *packetLink) Close() error {
	p.socket.Close()
	<-p.readDone
	return p.device.Close()
}

func (t *httpTunnel) attachOpenVPN(encoded string) (int, error) {
	var config struct {
		Addresses, DNS []string
		MTU            int
	}
	if err := json.Unmarshal([]byte(encoded), &config); err != nil || config.MTU < 576 || config.MTU > 9000 {
		return -1, errors.New("invalid packet link")
	}
	ips, err := parseAddresses(config.Addresses)
	if err != nil {
		return -1, err
	}
	dns, err := parseAddresses(config.DNS)
	if err != nil {
		return -1, err
	}
	pair, err := unix.Socketpair(unix.AF_UNIX, unix.SOCK_DGRAM|socketCloseFlag, 0)
	if err != nil {
		return -1, err
	}
	var buffers packetBufferDetails
	if iosOpenVPNPacketDiagnostics {
		buffers = configurePacketBuffers(pair)
	}
	unix.CloseOnExec(pair[0])
	unix.CloseOnExec(pair[1])
	file := os.NewFile(uintptr(pair[0]), "openvpn-netstack")
	socket, err := net.FileConn(file)
	file.Close()
	if err != nil {
		unix.Close(pair[1])
		return -1, err
	}
	dev, network, err := netstack.CreateNetTUN(ips, dns, config.MTU)
	if err != nil {
		socket.Close()
		unix.Close(pair[1])
		return -1, err
	}
	link := &packetLink{device: dev, socket: socket, readDone: make(chan struct{}), buffers: buffers, mtu: config.MTU}
	t.mu.Lock()
	if t.closed || t.device != nil {
		t.mu.Unlock()
		socket.Close()
		dev.Close()
		unix.Close(pair[1])
		return -1, errors.New("session changed")
	}
	previous, oldTransport, oldRefresh := t.packetLink, t.transport, t.refreshTransport
	t.packetLink, t.transport = link, privateTransport(network.DialContext)
	t.refreshTransport = newRefreshTransport(t.transport)
	t.mu.Unlock()
	if oldTransport != nil {
		oldTransport.CloseIdleConnections()
	}
	if oldRefresh != nil {
		oldRefresh.CloseIdleConnections()
	}
	if previous != nil {
		previous.Close()
	}
	go link.readVPN()
	go link.writeVPN()
	return pair[1], nil
}

func (p *packetLink) readVPN() {
	defer close(p.readDone)
	buf := make([]byte, 65535)
	for {
		n, err := p.socket.Read(buf)
		if err != nil || n == 0 {
			if iosOpenVPNPacketDiagnostics && err != nil && !errors.Is(err, net.ErrClosed) {
				p.readErrors.Add(1)
			}
			return
		}
		if iosOpenVPNPacketDiagnostics {
			p.rxPackets.Add(1)
			p.rxBytes.Add(int64(n))
		}
		if _, err = p.device.Write([][]byte{buf[:n]}, 0); err != nil {
			if iosOpenVPNPacketDiagnostics {
				p.injectErrors.Add(1)
			}
			return
		}
	}
}
func (p *packetLink) writeVPN() {
	buffers := [][]byte{make([]byte, 65535)}
	sizes := make([]int, 1)
	for {
		n, err := p.device.Read(buffers, sizes, 0)
		if err != nil || n == 0 {
			return
		}
		// Keep draining netstack notifications while Close shuts down the socket and NIC.
		written, err := p.socket.Write(buffers[0][:sizes[0]])
		if err != nil || written != sizes[0] {
			if iosOpenVPNPacketDiagnostics && !errors.Is(err, net.ErrClosed) {
				p.writeErrors.Add(1)
			}
			continue
		}
		if iosOpenVPNPacketDiagnostics {
			p.txPackets.Add(1)
			p.txBytes.Add(int64(written))
		}
	}
}
