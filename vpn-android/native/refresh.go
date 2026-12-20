package main

import (
	"crypto/subtle"
	"errors"
	"io"
	"net"
	"net/http"
	"strings"
)

// The local request is an envelope only. Never copy its credentials, cookies,
// or routing headers to the remote origin or expose a redirect to URLSession.
func (t *httpTunnel) serveRefresh(w http.ResponseWriter, r *http.Request) {
	w.Header().Set("Cache-Control", "no-store")
	if subtle.ConstantTimeCompare([]byte(r.Header.Get("Authorization")), []byte("Bearer "+t.token)) != 1 {
		t.proxyChallenges.Add(1)
		w.WriteHeader(http.StatusUnauthorized)
		return
	}
	t.proxyAccepted.Add(1)
	t.mu.Lock()
	transport, closed := t.refreshTransport, t.closed
	t.mu.Unlock()
	if closed || transport == nil {
		w.WriteHeader(http.StatusServiceUnavailable)
		return
	}
	target, err := io.ReadAll(http.MaxBytesReader(w, r.Body, 64<<10))
	if err != nil || preparePlayback(r.Context(), string(target)) != useProxyScope {
		w.WriteHeader(http.StatusBadRequest)
		return
	}
	req, err := http.NewRequestWithContext(r.Context(), http.MethodGet, string(target), nil)
	if err != nil {
		w.WriteHeader(http.StatusBadRequest)
		return
	}
	req.Header.Set("User-Agent", r.UserAgent())
	req.Header.Set("Accept", "*/*")
	// Request identity so both file downloads and JSON readers get plain data.
	req.Header.Set("Accept-Encoding", "identity")
	client := http.Client{Transport: refreshRoute{t, transport}, CheckRedirect: func(next *http.Request, via []*http.Request) error {
		if len(via) >= 10 || preparePlayback(next.Context(), next.URL.String()) != useProxyScope ||
			(via[len(via)-1].URL.Scheme == "https" && next.URL.Scheme != "https") {
			return errors.New("blocked refresh redirect")
		}
		next.Header.Del("Referer")
		return nil
	}}
	response, err := client.Do(req)
	if err != nil {
		w.WriteHeader(http.StatusBadGateway)
		return
	}
	defer response.Body.Close()
	if response.StatusCode == http.StatusProxyAuthRequired {
		t.upstream407.Add(1)
	}
	for _, name := range []string{"Content-Type", "Content-Length", "Content-Encoding"} {
		if value := response.Header.Get(name); value != "" {
			w.Header().Set(name, value)
		}
	}
	w.WriteHeader(response.StatusCode)
	if _, err := io.Copy(w, response.Body); err != nil {
		panic(http.ErrAbortHandler)
	}
}

// Only literal private addresses on a connected physical LAN qualify. Never
// resolve a hostname outside the tunnel to decide whether it should bypass it.
func (t *httpTunnel) bypass(host string, https bool) bool {
	if https && t.httpOnly.Load() {
		return true
	}
	if !t.allowLAN.Load() {
		return false
	}
	ip := net.ParseIP(host)
	if ip == nil || !ip.IsPrivate() {
		return false
	}
	interfaces, err := net.Interfaces()
	if err != nil {
		return false
	}
	for _, iface := range interfaces {
		if !strings.HasPrefix(iface.Name, "en") || iface.Flags&net.FlagUp == 0 || iface.Flags&(net.FlagLoopback|net.FlagPointToPoint) != 0 {
			continue
		}
		addresses, _ := iface.Addrs()
		for _, a := range addresses {
			if network, ok := a.(*net.IPNet); ok && network.IP.IsPrivate() && network.Contains(ip) {
				return true
			}
		}
	}
	return false
}

type refreshRoute struct {
	tunnel    *httpTunnel
	protected *http.Transport
}

func (route refreshRoute) RoundTrip(r *http.Request) (*http.Response, error) {
	if route.tunnel.isClosed() {
		return nil, errors.New("session closed")
	}
	if route.tunnel.bypass(r.URL.Hostname(), r.URL.Scheme == "https") {
		return route.tunnel.direct.RoundTrip(r)
	}
	return route.protected.RoundTrip(r)
}
