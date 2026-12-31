package main

import (
	"context"
	"fmt"
	"io"
	"net"
	"net/http"
	"time"
)

const throughputBytes = 16 * 1024 * 1024
const throughputEndpoint = "https://speed.cloudflare.com/__down?bytes=16777216"

// A single bounded HTTPS flow over the private dialer. This isolates tunnel
// performance from the player and never falls back to the system connection.
// It is explicitly triggered by the diagnostic screen, not by startup.
func (t *httpTunnel) throughput() string {
	t.mu.Lock()
	transport := t.transport
	closed := t.closed
	t.mu.Unlock()
	if closed || transport == nil || transport.DialContext == nil || transport.DialTLS != nil || transport.DialTLSContext != nil {
		return "VPN not connected"
	}
	test := transport.Clone()
	test.Proxy = nil
	test.DisableKeepAlives = true
	defer test.CloseIdleConnections()
	ctx, cancel := context.WithTimeout(context.Background(), 15*time.Second)
	defer cancel()
	// net/http can detach the dial from a request's cancellation to allow
	// connection reuse. Own this one-shot dial lifetime explicitly.
	test.DialContext = func(parent context.Context, network, address string) (net.Conn, error) {
		dialCtx, dialCancel := context.WithCancel(parent)
		stop := context.AfterFunc(ctx, dialCancel)
		defer stop()
		defer dialCancel()
		if ctx.Err() != nil {
			return nil, ctx.Err()
		}
		conn, err := transport.DialContext(dialCtx, network, address)
		if err != nil {
			if conn != nil {
				conn.Close()
			}
			return nil, err
		}
		if ctx.Err() != nil {
			conn.Close()
			return nil, ctx.Err()
		}
		return &probeConnection{Conn: conn, stop: context.AfterFunc(ctx, func() { conn.Close() })}, nil
	}
	return measureTunnelThroughput(ctx, test, throughputEndpoint, throughputBytes)
}

// RoundTrip does not follow redirects. No endpoint, credentials or raw errors
// appear in the report. The limit also covers a server ignoring the byte count.
func measureTunnelThroughput(ctx context.Context, transport http.RoundTripper, endpoint string, limit int64) string {
	request, err := http.NewRequestWithContext(ctx, http.MethodGet, endpoint, nil)
	if err != nil {
		return "Speed test unavailable"
	}
	request.Header.Set("Cache-Control", "no-cache")
	request.Header.Set("Accept-Encoding", "identity")
	started := time.Now()
	response, err := transport.RoundTrip(request)
	if err != nil {
		return "Speed test connection failed"
	}
	defer response.Body.Close()
	if response.StatusCode != http.StatusOK {
		return fmt.Sprintf("Speed test HTTP %d", response.StatusCode)
	}
	headerTime := time.Since(started)
	bodyStarted := time.Now()
	n, err := io.CopyN(io.Discard, response.Body, limit)
	elapsed := time.Since(bodyStarted)
	if n == 0 {
		return "Speed test received no data"
	}
	seconds := elapsed.Seconds()
	if seconds < 0.001 {
		seconds = 0.001
	}
	suffix := "complete"
	if err != nil {
		suffix = "partial"
	}
	return fmt.Sprintf("%.1f Mbps · %.1f MiB in %.2fs · headers %.0fms · %s", float64(n)*8/seconds/1e6, float64(n)/(1024*1024), seconds, float64(headerTime.Microseconds())/1000, suffix)
}
