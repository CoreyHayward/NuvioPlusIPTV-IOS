package main

import (
	"context"
	"crypto/subtle"
	"crypto/tls"
	"encoding/base64"
	"encoding/json"
	"errors"
	"io"
	"log"
	"net"
	"net/http"
	"net/http/httputil"
	"net/netip"
	"net/url"
	"strconv"
	"strings"
	"sync"
	"sync/atomic"
	"time"

	"golang.zx2c4.com/wireguard/conn"
	"golang.zx2c4.com/wireguard/device"
	"nuvio-vpn-http/internal/netstack"
)

// This backend has no Android TUN interface or OS routes. Only authenticated local
// playback proxy requests enter its WireGuard netstack; other app traffic stays direct.
type tunnelInput struct {
	UAPI        string   `json:"uapi"`
	Addresses   []string `json:"addresses"`
	DNS         []string `json:"dns"`
	MTU         int      `json:"mtu"`
	Token       string   `json:"token"`
	TunnelHTTPS bool     `json:"tunnelHttps"`
}

const refreshProxyHeader = "X-Nuvio-Vpn-Refresh"

type httpTunnel struct {
	httpOnly, allowLAN  atomic.Bool
	openVPNBufferTuning atomic.Bool
	proxyChallenges     atomic.Int64
	proxyAccepted       atomic.Int64
	upstream407         atomic.Int64
	device              *device.Device
	packetLink          io.Closer
	transport           *http.Transport
	refreshTransport    *http.Transport
	direct              *http.Transport
	server              *http.Server
	listener            net.Listener
	token               string
	tunnelHTTPS         bool
	mu                  sync.Mutex
	closed              bool
	probeGate           chan struct{}
	probeCancel         context.CancelFunc
	hijacked            map[net.Conn]bool
	once                sync.Once
}

func decodeInput(encoded string) (tunnelInput, error) {
	var input tunnelInput
	if len(encoded) > 1<<20 {
		return input, errors.New("configuration limit")
	}
	decoder := json.NewDecoder(strings.NewReader(encoded))
	decoder.DisallowUnknownFields()
	if err := decoder.Decode(&input); err != nil {
		return input, errors.New("configuration format")
	}
	if len(input.Token) < 32 || len(input.Token) > 64 || input.MTU < 1280 || input.MTU > 9000 {
		return input, errors.New("configuration values")
	}
	return input, nil
}

// A proxy without a configuration can carry direct HTTPS, but cannot send remote HTTP.
// The Android request barrier installs the selected configuration on first HTTP demand.
func newHTTPTunnel(encoded string) (*httpTunnel, error) {
	input, err := decodeInput(encoded)
	if err != nil {
		return nil, err
	}
	listener, err := net.Listen("tcp4", "127.0.0.1:0")
	if err != nil {
		return nil, errors.New("proxy initialization")
	}
	tunnel := &httpTunnel{listener: listener, token: input.Token, tunnelHTTPS: input.TunnelHTTPS, hijacked: make(map[net.Conn]bool),
		direct: &http.Transport{Proxy: nil, DialContext: (&net.Dialer{Timeout: 15 * time.Second}).DialContext,
			DisableCompression: true, ResponseHeaderTimeout: 20 * time.Second}}
	if input.UAPI != "" {
		if err = tunnel.configure(input); err != nil {
			listener.Close()
			return nil, err
		}
	}
	tunnel.server = &http.Server{Handler: tunnel, ReadHeaderTimeout: 10 * time.Second,
		IdleTimeout: 60 * time.Second, MaxHeaderBytes: 64 << 10, ErrorLog: log.New(io.Discard, "", 0)}
	go func() { _ = tunnel.server.Serve(listener) }()
	return tunnel, nil
}

func (t *httpTunnel) configure(input tunnelInput) error {
	if input.Token != t.token {
		return errors.New("session mismatch")
	}
	addresses, err := parseAddresses(input.Addresses)
	if err != nil {
		return err
	}
	dns, err := parseAddresses(input.DNS)
	if err != nil {
		return err
	}
	tun, network, err := netstack.CreateNetTUN(addresses, dns, input.MTU)
	if err != nil {
		return errors.New("netstack initialization")
	}
	quiet := func(string, ...any) {}
	dev := device.NewDevice(tun, conn.NewDefaultBind(), &device.Logger{Verbosef: quiet, Errorf: quiet})
	if err = dev.IpcSet(input.UAPI); err != nil {
		dev.Close()
		return errors.New("WireGuard profile configuration was rejected")
	}
	if err = dev.Up(); err != nil {
		dev.Close()
		return errors.New("WireGuard device startup failed")
	}
	transport := privateTransport(network.DialContext)
	refresh := newRefreshTransport(transport)
	t.mu.Lock()
	if t.closed || t.device != nil {
		t.mu.Unlock()
		transport.CloseIdleConnections()
		refresh.CloseIdleConnections()
		dev.Close()
		return errors.New("session unavailable")
	}
	t.device, t.transport, t.refreshTransport = dev, transport, refresh
	t.mu.Unlock()
	return nil
}

func privateTransport(dial func(context.Context, string, string) (net.Conn, error)) *http.Transport {
	return &http.Transport{Proxy: nil, DialContext: tunnelDial(dial, 15*time.Second, 250*time.Millisecond), DisableCompression: true,
		TLSHandshakeTimeout: 5 * time.Second, ResponseHeaderTimeout: 20 * time.Second,
		MaxIdleConns: 64, MaxIdleConnsPerHost: 32, IdleConnTimeout: 60 * time.Second}
}

func newRefreshTransport(playback *http.Transport) *http.Transport {
	refresh := playback.Clone()
	// Some provider EPGs spend minutes generating the document before sending headers.
	refresh.ResponseHeaderTimeout = 4 * time.Minute
	return refresh
}

func parseAddresses(values []string) ([]netip.Addr, error) {
	if len(values) == 0 || len(values) > 8 {
		return nil, errors.New("address count")
	}
	addresses := make([]netip.Addr, 0, len(values))
	for _, value := range values {
		address, err := netip.ParseAddr(value)
		if err != nil || address.IsUnspecified() || address.IsMulticast() || address.IsLoopback() || address.Zone() != "" {
			return nil, errors.New("address value")
		}
		addresses = append(addresses, address)
	}
	return addresses, nil
}

func (t *httpTunnel) port() int { return t.listener.Addr().(*net.TCPAddr).Port }

// Values shared with HttpStreamTunnel.preparePlayback. Unknown values fail closed.
type playbackPreparation int

const (
	blockPlayback playbackPreparation = iota
	useProxyScope
	useLocalNetwork
)

func (t *httpTunnel) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if !loopbackDirectAllowed() && r.Method == http.MethodPost && !r.URL.IsAbs() && r.URL.Path == "/nuvio-refresh" {
		t.serveRefresh(w, r)
		return
	}
	t.servePlayback(w, r, preparePlayback)
}

func (t *httpTunnel) servePlayback(w http.ResponseWriter, r *http.Request, prepare func(context.Context, string) playbackPreparation) {
	wanted := "Basic " + base64.StdEncoding.EncodeToString([]byte("nuvio:"+t.token))
	if subtle.ConstantTimeCompare([]byte(r.Header.Get("Proxy-Authorization")), []byte(wanted)) != 1 {
		t.proxyChallenges.Add(1)
		w.Header().Set("Proxy-Authenticate", `Basic realm="Nuvio playback"`)
		http.Error(w, "Proxy authentication required", http.StatusProxyAuthRequired)
		return
	}
	t.proxyAccepted.Add(1)
	address := r.URL.String()
	if r.Method == http.MethodConnect {
		address = "https://" + r.Host
	} else if r.URL.Scheme != "http" || r.URL.Host == "" || r.URL.User != nil {
		http.Error(w, "Unsupported proxy request", http.StatusBadRequest)
		return
	}
	decision := prepare(r.Context(), address)
	if decision == useProxyScope {
		host := r.URL.Hostname()
		if r.Method == http.MethodConnect {
			host, _, _ = net.SplitHostPort(r.Host)
		}
		if t.bypass(host, r.Method == http.MethodConnect) {
			decision = useLocalNetwork
		}
	}
	if (decision != useProxyScope && decision != useLocalNetwork) || t.isClosed() {
		http.Error(w, "Protected stream unavailable", 503)
		return
	}
	if r.Method == http.MethodConnect {
		t.connect(w, r, decision)
		return
	}
	t.mu.Lock()
	transport := t.transport
	if decision == useLocalNetwork || (loopbackDirectAllowed() && isLoopback(r.URL.Hostname())) {
		transport = t.direct
	} else if r.Header.Get(refreshProxyHeader) == "1" {
		transport = t.refreshTransport
	}
	t.mu.Unlock()
	if transport == nil {
		http.Error(w, "Protected stream unavailable", 503)
		return
	}
	proxy := &httputil.ReverseProxy{
		ModifyResponse: func(response *http.Response) error {
			if response.StatusCode == http.StatusProxyAuthRequired {
				t.upstream407.Add(1)
			}
			return nil
		},
		Rewrite: func(request *httputil.ProxyRequest) {
			request.Out.Header.Del("Proxy-Authorization")
			request.Out.Header.Del(refreshProxyHeader)
			// Signed stream queries and caller-supplied forwarding headers stay intact.
			request.Out.URL.RawQuery = request.In.URL.RawQuery
			for _, name := range []string{"Forwarded", "X-Forwarded-For", "X-Forwarded-Host", "X-Forwarded-Proto"} {
				if values, ok := request.In.Header[name]; ok {
					request.Out.Header[name] = append([]string(nil), values...)
				}
			}
		},
		Transport: transport, FlushInterval: -1, BufferPool: playbackResponseBuffers,
		ErrorLog: log.New(io.Discard, "", 0),
		ErrorHandler: func(w http.ResponseWriter, _ *http.Request, _ error) {
			http.Error(w, "Protected stream unavailable", http.StatusBadGateway)
		},
	}
	proxy.ServeHTTP(w, r)
}

// Native players may send HTTPS CONNECT to their configured proxy. Preserve
// their TLS handshake/certificate behavior and keep HTTPS outside HTTP-only VPN.
func (t *httpTunnel) connect(w http.ResponseWriter, r *http.Request, decision playbackPreparation) {
	if _, _, err := net.SplitHostPort(r.Host); err != nil {
		http.Error(w, "Invalid CONNECT target", http.StatusBadRequest)
		return
	}
	host, _, _ := net.SplitHostPort(r.Host)
	t.mu.Lock()
	transport := t.direct
	if t.tunnelHTTPS && decision != useLocalNetwork && (!loopbackDirectAllowed() || !isLoopback(host)) {
		transport = t.transport
	}
	t.mu.Unlock()
	if transport == nil {
		http.Error(w, "Protected stream unavailable", 503)
		return
	}
	upstream, err := transport.DialContext(r.Context(), "tcp", r.Host)
	if err != nil {
		http.Error(w, "Stream unavailable", http.StatusBadGateway)
		return
	}
	hijacker, ok := w.(http.Hijacker)
	if !ok {
		upstream.Close()
		http.Error(w, "CONNECT unavailable", 500)
		return
	}
	client, buffered, err := hijacker.Hijack()
	if err != nil {
		upstream.Close()
		return
	}
	t.mu.Lock()
	if t.closed {
		t.mu.Unlock()
		client.Close()
		upstream.Close()
		return
	}
	t.hijacked[client], t.hijacked[upstream] = true, true
	t.mu.Unlock()
	defer func() {
		client.Close()
		upstream.Close()
		t.mu.Lock()
		delete(t.hijacked, client)
		delete(t.hijacked, upstream)
		t.mu.Unlock()
	}()
	if _, err = buffered.WriteString("HTTP/1.1 200 Connection Established\r\n\r\n"); err != nil {
		return
	}
	if err = buffered.Flush(); err != nil {
		return
	}
	done := make(chan struct{}, 2)
	go func() { _, _ = io.Copy(client, upstream); done <- struct{}{} }()
	go func() { _, _ = io.Copy(upstream, buffered); done <- struct{}{} }()
	<-done
	client.Close()
	upstream.Close()
	<-done
}

func (t *httpTunnel) stats() (rx, tx, handshake int64) {
	t.mu.Lock()
	dev := t.device
	t.mu.Unlock()
	if dev == nil {
		return
	}
	config, err := dev.IpcGet()
	if err != nil {
		return
	}
	var seconds, nanos int64
	for _, line := range strings.Split(config, "\n") {
		key, value, found := strings.Cut(line, "=")
		if !found {
			continue
		}
		number, err := strconv.ParseInt(value, 10, 64)
		if err != nil || number < 0 {
			continue
		}
		switch key {
		case "rx_bytes":
			rx += number
		case "tx_bytes":
			tx += number
		case "last_handshake_time_sec":
			seconds = number
		case "last_handshake_time_nsec":
			nanos = number
		}
	}
	return rx, tx, seconds*1000 + nanos/1000000
}

func (t *httpTunnel) probe() string {
	ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
	defer cancel()
	return t.probeContext(ctx)
}

func (t *httpTunnel) probeContext(parent context.Context) string {
	return t.probeResultContext(parent).summary
}

// The existing JNI string gains safe diagnostics only on failure. Readiness
// still receives exactly "ok" only after all existing verification gates pass.
func (t *httpTunnel) probeDetailed() string {
	ctx, cancel := context.WithTimeout(context.Background(), 8*time.Second)
	defer cancel()
	return t.probeResultContext(ctx).wire()
}

func (t *httpTunnel) probeResultContext(parent context.Context) probeReport {
	t.mu.Lock()
	if t.probeGate == nil {
		t.probeGate = make(chan struct{}, 1)
	}
	gate := t.probeGate
	t.mu.Unlock()
	select {
	case gate <- struct{}{}:
		defer func() { <-gate }()
	case <-parent.Done():
		return probeReport{summary: probeContextDetail(parent.Err())}
	}
	ctx, cancel := context.WithCancel(parent)
	t.mu.Lock()
	transport := t.transport
	if t.closed || transport == nil || ctx.Err() != nil {
		t.mu.Unlock()
		reason := "unavailable"
		if ctx.Err() != nil {
			reason = probeContextDetail(ctx.Err())
		}
		cancel()
		return probeReport{summary: reason}
	}
	t.probeCancel = cancel
	t.mu.Unlock()
	defer func() {
		cancel()
		t.mu.Lock()
		t.probeCancel = nil
		t.mu.Unlock()
	}()
	if result := probeHTTPSReport(ctx, transport); result.summary != probeOK {
		return result
	}
	if ctx.Err() != nil {
		return probeReport{summary: probeContextDetail(ctx.Err())}
	}
	t.mu.Lock()
	openVPN := t.packetLink != nil
	available := !t.closed && t.transport == transport
	t.mu.Unlock()
	if !available {
		return probeReport{summary: "unavailable"}
	}
	if openVPN {
		return probeReport{summary: probeOK}
	}
	rx, _, handshake := t.stats()
	if rx > 0 && handshake > 0 && time.Now().UnixMilli()-handshake <= 180000 {
		return probeReport{summary: probeOK}
	}
	return probeReport{summary: "handshake_unverified"}
}

func (t *httpTunnel) egress() string {
	return t.egressAt("https://api.ipify.org")
}

// egressAt checks a user-selected HTTPS echo endpoint over the private VPN transport. Redirects are
// intentionally not followed, credentials in the URL are rejected, and the response is bounded.
func (t *httpTunnel) egressAt(endpoint string) string {
	address, _ := t.lookupEgress(endpoint, 5*time.Second)
	return address
}

// Only fixed diagnostic codes cross the bridge. Never return URLs, errors or response text.
func (t *httpTunnel) lookupEgress(endpoint string, budget time.Duration) (string, string) {
	ctx, cancel := context.WithTimeout(context.Background(), budget)
	defer cancel()
	parsed, err := url.Parse(endpoint)
	if err != nil || !strings.EqualFold(parsed.Scheme, "https") || parsed.Host == "" || parsed.User != nil {
		return "", "url"
	}
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, parsed.String(), nil)
	if err != nil {
		return "", "url"
	}
	t.mu.Lock()
	transport := t.transport
	t.mu.Unlock()
	if transport == nil {
		return "", "unavailable"
	}
	request.Header.Set("Accept", "text/plain")
	response, err := transport.RoundTrip(request)
	if err != nil {
		var dns *net.DNSError
		var cert *tls.CertificateVerificationError
		var network net.Error
		switch {
		case errors.As(err, &dns):
			return "", "dns"
		case errors.As(err, &cert):
			return "", "certificate"
		case ctx.Err() != nil || (errors.As(err, &network) && network.Timeout()):
			return "", "timeout"
		}
		return "", "connect"
	}
	defer response.Body.Close()
	if response.StatusCode != http.StatusOK {
		return "", "http " + strconv.Itoa(response.StatusCode)
	}
	body, err := io.ReadAll(io.LimitReader(response.Body, 65))
	if err != nil {
		if ctx.Err() != nil {
			return "", "timeout"
		}
		return "", "read"
	}
	if len(body) > 64 {
		return "", "format"
	}
	address, err := netip.ParseAddr(strings.TrimSpace(string(body)))
	if err != nil {
		return "", "format"
	}
	t.mu.Lock()
	current := !t.closed && transport == t.transport
	t.mu.Unlock()
	if !current {
		return "", "unavailable"
	}
	return address.String(), ""
}

func (t *httpTunnel) close() {
	t.once.Do(func() {
		t.mu.Lock()
		t.closed = true
		if t.probeCancel != nil {
			t.probeCancel()
		}
		for connection := range t.hijacked {
			connection.Close()
		}
		t.mu.Unlock()
		t.server.Close()
		if t.packetLink != nil {
			t.packetLink.Close()
		}
		if t.transport != nil {
			t.transport.CloseIdleConnections()
		}
		if t.refreshTransport != nil {
			t.refreshTransport.CloseIdleConnections()
		}
		if t.direct != nil {
			t.direct.CloseIdleConnections()
		}
		if t.device != nil {
			t.device.Close()
		}
	})
}

func main() {}

func (t *httpTunnel) isClosed() bool { t.mu.Lock(); defer t.mu.Unlock(); return t.closed }
func isLoopback(host string) bool {
	if strings.EqualFold(host, "localhost") {
		return true
	}
	address, err := netip.ParseAddr(host)
	return err == nil && address.IsLoopback()
}
