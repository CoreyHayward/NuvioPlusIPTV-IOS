//go:build linux || android

package main

import (
	"testing"

	"golang.org/x/sys/unix"
)

func TestPacketBufferTuning(t *testing.T) {
	pair, err := unix.Socketpair(unix.AF_UNIX, unix.SOCK_DGRAM|socketCloseFlag, 0)
	if err != nil {
		t.Fatal(err)
	}
	defer unix.Close(pair[0])
	defer unix.Close(pair[1])
	original := configurePacketBuffers(pair, false)
	if original.tuned || original.before != original.after || original.tuneErrors != 0 {
		t.Fatalf("baseline changed sockets: %+v", original)
	}
	tuned := configurePacketBuffers(pair, true)
	if !tuned.tuned || tuned.tuneErrors != 0 || tuned.before != original.after {
		t.Fatalf("tuning failed: %+v", tuned)
	}
	// Kernel limits/rounding vary. The reported values must match reality,
	// and a successful option call must retain a usable receive queue.
	if tuned.after != packetSocketBuffers(pair) {
		t.Fatalf("reported buffers differ: %+v", tuned)
	}
	for _, n := range tuned.after {
		if n < 4096 {
			t.Fatalf("unusable buffer: %+v", tuned)
		}
	}
	payload := make([]byte, 1500)
	if n, err := unix.Write(pair[0], payload); err != nil || n != len(payload) {
		t.Fatalf("write packet = %d, %v", n, err)
	}
	if n, err := unix.Read(pair[1], make([]byte, 1500)); err != nil || n != len(payload) {
		t.Fatalf("read packet = %d, %v", n, err)
	}
}
