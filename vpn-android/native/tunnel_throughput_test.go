package main

import (
	"context"
	"io"
	"net/http"
	"strings"
	"testing"
)

type throughputRoundTrip func(*http.Request) (*http.Response, error)

func (f throughputRoundTrip) RoundTrip(r *http.Request) (*http.Response, error) { return f(r) }

type throughputCountingReader struct {
	n    int
	left int
}

func (r *throughputCountingReader) Read(p []byte) (int, error) {
	if r.left <= 0 {
		return 0, io.EOF
	}
	if len(p) > r.left {
		p = p[:r.left]
	}
	r.n += len(p)
	r.left -= len(p)
	return len(p), nil
}

func TestThroughputReadsOnlyBudgetAndDoesNotFollowRedirects(t *testing.T) {
	body := &throughputCountingReader{left: 4 * 1024 * 1024}
	requests := 0
	transport := throughputRoundTrip(func(req *http.Request) (*http.Response, error) {
		requests++
		if req.URL.String() != throughputEndpoint || req.Header.Get("Accept-Encoding") != "identity" {
			t.Fatalf("unexpected request: %v", req)
		}
		return &http.Response{StatusCode: 200, Body: io.NopCloser(body)}, nil
	})
	report := measureTunnelThroughput(context.Background(), transport, throughputEndpoint, 1024*1024)
	if requests != 1 || body.n != 1024*1024 || !strings.Contains(report, "complete") || !strings.Contains(report, "1.0 MiB") {
		t.Fatalf("unbounded/incorrect report: %d, %d, %s", requests, body.n, report)
	}

	requests = 0
	redirect := throughputRoundTrip(func(req *http.Request) (*http.Response, error) {
		requests++
		return &http.Response{StatusCode: 302, Header: http.Header{"Location": []string{"https://example.invalid/"}}, Body: io.NopCloser(strings.NewReader(""))}, nil
	})
	if report := measureTunnelThroughput(context.Background(), redirect, throughputEndpoint, 1024); requests != 1 || report != "Speed test HTTP 302" {
		t.Fatalf("redirect followed: %d, %s", requests, report)
	}
}

func TestThroughputPartialAndDisconnected(t *testing.T) {
	transport := throughputRoundTrip(func(_ *http.Request) (*http.Response, error) {
		return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader("abc"))}, nil
	})
	if report := measureTunnelThroughput(context.Background(), transport, throughputEndpoint, 10); !strings.Contains(report, "partial") {
		t.Fatalf("expected partial report: %s", report)
	}
	if report := (&httpTunnel{}).throughput(); report != "VPN not connected" {
		t.Fatalf("test without tunnel: %s", report)
	}
}
