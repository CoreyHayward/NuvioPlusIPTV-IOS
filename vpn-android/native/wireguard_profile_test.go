package main

import (
	"encoding/base64"
	"strings"
	"testing"
)

func TestParseWireGuardProfileCreatesUserspaceConfiguration(t *testing.T) {
	privateKey := base64.StdEncoding.EncodeToString(make([]byte, 32))
	peerKeyBytes := make([]byte, 32)
	peerKeyBytes[0] = 1
	peerKey := base64.StdEncoding.EncodeToString(peerKeyBytes)
	profile := "[Interface]\nPrivateKey = " + privateKey + "\nAddress = 10.64.0.2/32, fd00::2/128\nDNS = 10.64.0.1\nMTU = 1380\n" +
		"[Peer]\nPublicKey = " + peerKey + "\nAllowedIPs = 0.0.0.0/0, ::/0\nEndpoint = vpn.example:51820\nPersistentKeepalive = 25\n"

	parsed, err := parseWireGuardProfile(profile)
	if err != nil {
		t.Fatalf("parse valid profile: %v", err)
	}
	if parsed.MTU != 1380 || len(parsed.Addresses) != 2 || parsed.Addresses[0] != "10.64.0.2" || len(parsed.DNS) != 1 {
		t.Fatalf("unexpected interface details: %#v", parsed)
	}
	for _, expected := range []string{
		"private_key=" + strings.Repeat("00", 32),
		"public_key=0100000000000000000000000000000000000000000000000000000000000000",
		"endpoint=vpn.example:51820",
		"persistent_keepalive_interval=25",
		"allowed_ip=0.0.0.0/0",
		"allowed_ip=::/0",
	} {
		if !strings.Contains(parsed.UAPI, expected+"\n") {
			t.Fatalf("UAPI omitted %q", expected)
		}
	}
}

func TestParseWireGuardProfileRejectsUnsafeOrUnsupportedInput(t *testing.T) {
	privateKey := base64.StdEncoding.EncodeToString(make([]byte, 32))
	peerKey := base64.StdEncoding.EncodeToString(append([]byte{1}, make([]byte, 31)...))
	valid := "[Interface]\nPrivateKey = " + privateKey + "\nAddress = 10.0.0.2/32\nDNS = 10.0.0.1\n" +
		"[Peer]\nPublicKey = " + peerKey + "\nAllowedIPs = 0.0.0.0/0\nEndpoint = vpn.example:51820\n"

	for name, profile := range map[string]string{
		"unknown interface setting": strings.Replace(valid, "[Peer]", "Table = off\n[Peer]", 1),
		"unknown peer setting":      strings.Replace(valid, "Endpoint = vpn.example:51820", "Endpoint = vpn.example:51820\nPreUp = unsafe", 1),
		"invalid endpoint":          strings.Replace(valid, "vpn.example:51820", "vpn.example:0", 1),
		"missing endpoint":          strings.Replace(valid, "Endpoint = vpn.example:51820\n", "", 1),
		"invalid key":               strings.Replace(valid, privateKey, "not-a-key", 1),
		"empty allowed IPs":         strings.Replace(valid, "AllowedIPs = 0.0.0.0/0\n", "", 1),
		"unsupported fwmark":        strings.Replace(valid, "Address = 10.0.0.2/32", "Address = 10.0.0.2/32\nFwMark = 0x1", 1),
		"missing DNS":               strings.Replace(valid, "DNS = 10.0.0.1\n", "", 1),
		"empty profile":             "",
	} {
		t.Run(name, func(t *testing.T) {
			if _, err := parseWireGuardProfile(profile); err == nil {
				t.Fatal("invalid profile was accepted")
			}
		})
	}
}
