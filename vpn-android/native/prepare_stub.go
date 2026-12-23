//go:build !android && !ios

package main

import "context"

// Host tests exercise the proxy/cryptographic transport independently of Android consent.
func preparePlayback(context.Context, string) playbackPreparation { return useProxyScope }

func loopbackDirectAllowed() bool { return true }
