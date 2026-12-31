//go:build ios

package main

/*
#include <stdlib.h>
*/
import "C"

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"net/netip"
	"net/url"
	"strings"
	"sync"
	"time"
	"unsafe"
)

const socketCloseFlag = 0

var iosNativeMu sync.Mutex
var iosNativeNext int64
var iosNativeTunnels = map[int64]*httpTunnel{}
var iosNativeStartFailure string

func failedIosStart(reason string) C.longlong {
	iosNativeMu.Lock()
	iosNativeStartFailure = reason
	iosNativeMu.Unlock()
	return 0
}

func preparePlayback(_ context.Context, address string) playbackPreparation {
	parsed, err := url.Parse(address)
	if err != nil || parsed.User != nil || parsed.Host == "" ||
		(!strings.EqualFold(parsed.Scheme, "http") && !strings.EqualFold(parsed.Scheme, "https")) {
		return blockPlayback
	}
	host := strings.TrimSuffix(strings.ToLower(parsed.Hostname()), ".")
	if host == "localhost" || strings.HasSuffix(host, ".localhost") {
		return blockPlayback
	}
	if ip, err := netip.ParseAddr(host); err == nil && ip.IsLoopback() {
		return blockPlayback
	}
	return useProxyScope
}

func loopbackDirectAllowed() bool { return false }

func nativeIosTunnel(id int64) *httpTunnel {
	iosNativeMu.Lock()
	defer iosNativeMu.Unlock()
	return iosNativeTunnels[id]
}

//export nuvioValidateProfile
func nuvioValidateProfile(profile *C.char) C.int {
	if profile == nil {
		return 0
	}
	if _, err := parseWireGuardProfile(C.GoString(profile)); err != nil {
		return 0
	}
	return 1
}

//export nuvioStartProfile
func nuvioStartProfile(profile *C.char) C.longlong {
	if profile == nil {
		return failedIosStart("profile missing")
	}
	input, err := profileForConnection(C.GoString(profile))
	if err != nil {
		return failedIosStart(err.Error())
	}
	return startIosTunnel(input)
}

//export nuvioOpenProxy
func nuvioOpenProxy(tuned C.int) C.longlong {
	id := startIosTunnel(tunnelInput{MTU: 1500})
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		tunnel.openVPNBufferTuning.Store(tuned != 0)
	}
	return id
}

//export nuvioPacketReport
func nuvioPacketReport(id C.longlong) *C.char {
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		return C.CString(tunnel.packetReport())
	}
	return C.CString("")
}

//export nuvioThroughput
func nuvioThroughput(id C.longlong) *C.char {
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		return C.CString(tunnel.throughput())
	}
	return C.CString("VPN not connected")
}

//export nuvioAttachPackets
func nuvioAttachPackets(id C.longlong, addresses, dns *C.char, mtu C.int) C.int {
	t := nativeIosTunnel(int64(id))
	if t == nil || addresses == nil || dns == nil {
		return -1
	}
	data, err := json.Marshal(struct {
		Addresses, DNS []string
		MTU            int
	}{strings.Split(C.GoString(addresses), ","), strings.Split(C.GoString(dns), ","), int(mtu)})
	if err != nil {
		return -1
	}
	fd, err := t.attachOpenVPN(string(data))
	if err != nil {
		return -1
	}
	return C.int(fd)
}

func startIosTunnel(input tunnelInput) C.longlong {
	secret := make([]byte, 24)
	if _, err := rand.Read(secret); err != nil {
		return failedIosStart("secure random generation failed")
	}
	input.Token = base64.RawURLEncoding.EncodeToString(secret)
	for index := range secret {
		secret[index] = 0
	}
	input.TunnelHTTPS = true
	encoded, err := json.Marshal(input)
	if err != nil {
		return failedIosStart("configuration encoding failed")
	}
	tunnel, err := newHTTPTunnel(string(encoded))
	if err != nil {
		return failedIosStart(err.Error())
	}
	iosNativeMu.Lock()
	if len(iosNativeTunnels) != 0 {
		iosNativeStartFailure = "another tunnel session is already active"
		iosNativeMu.Unlock()
		tunnel.close()
		return 0
	}
	iosNativeNext++
	iosNativeTunnels[iosNativeNext] = tunnel
	iosNativeStartFailure = ""
	next := iosNativeNext
	iosNativeMu.Unlock()
	return C.longlong(next)
}

//export nuvioStartFailure
func nuvioStartFailure() *C.char {
	iosNativeMu.Lock()
	reason := iosNativeStartFailure
	iosNativeMu.Unlock()
	return C.CString(reason)
}

//export nuvioStop
func nuvioStop(id C.longlong) {
	iosNativeMu.Lock()
	tunnel := iosNativeTunnels[int64(id)]
	delete(iosNativeTunnels, int64(id))
	iosNativeMu.Unlock()
	if tunnel != nil {
		tunnel.close()
	}
}

//export nuvioPort
func nuvioPort(id C.longlong) C.int {
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		return C.int(tunnel.port())
	}
	return 0
}

//export nuvioToken
func nuvioToken(id C.longlong) *C.char {
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		return C.CString(tunnel.token)
	}
	return nil
}

//export nuvioProxyCounts
func nuvioProxyCounts(id C.longlong, output *C.longlong) {
	values := (*[3]C.longlong)(unsafe.Pointer(output))
	*values = [3]C.longlong{}
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		*values = [3]C.longlong{C.longlong(tunnel.proxyChallenges.Load()), C.longlong(tunnel.proxyAccepted.Load()), C.longlong(tunnel.upstream407.Load())}
	}
}

//export nuvioStats
func nuvioStats(id C.longlong, output *C.longlong) {
	values := (*[3]C.longlong)(unsafe.Pointer(output))
	*values = [3]C.longlong{}
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		rx, tx, handshake := tunnel.stats()
		*values = [3]C.longlong{C.longlong(rx), C.longlong(tx), C.longlong(handshake)}
	}
}

//export nuvioProbe
func nuvioProbe(id C.longlong) *C.char {
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		return C.CString(tunnel.probe())
	}
	return C.CString("unavailable")
}

//export nuvioEgressAt
func nuvioEgressAt(id C.longlong, endpoint *C.char) *C.char {
	if endpoint == nil {
		return nil
	}
	if tunnel := nativeIosTunnel(int64(id)); tunnel != nil {
		address, reason := tunnel.lookupEgress(C.GoString(endpoint), 15*time.Second)
		if reason != "" {
			return C.CString("error:" + reason)
		}
		return C.CString(address)
	}
	return nil
}

//export nuvioReadBundle
func nuvioReadBundle(data *C.char, size C.int) *C.char {
	if data == nil || size <= 0 || size > 1<<20 {
		return nil
	}
	value := openVPNBundle(C.GoBytes(unsafe.Pointer(data), size))
	if value == "" {
		return nil
	}
	return C.CString(value)
}

//export nuvioPolicy
func nuvioPolicy(id C.longlong, httpOnly, lan C.int) {
	if t := nativeIosTunnel(int64(id)); t != nil {
		t.httpOnly.Store(httpOnly != 0)
		t.allowLAN.Store(lan != 0)
	}
}
