package main

import (
	"bufio"
	"context"
	"encoding/base64"
	"encoding/hex"
	"errors"
	"net"
	"net/netip"
	"strconv"
	"strings"
	"time"
)

type wireGuardPeer struct {
	fields map[string]string
}

// parseWireGuardProfile accepts the self-contained WireGuard INI subset supported by the
// Android tunnel and turns it into the userspace device UAPI. Secret material is never returned
// in an error or diagnostic string.
func parseWireGuardProfile(contents string) (tunnelInput, error) {
	return parseProfileWithResolver(contents, nil)
}

// Validation stays offline. Only a connection attempt resolves peer names,
// before WireGuard's numeric-only endpoint parser sees the configuration.
func profileForConnection(contents string) (tunnelInput, error) {
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	return parseProfileWithResolver(contents, func(host string) (netip.Addr, error) {
		addresses, err := net.DefaultResolver.LookupNetIP(ctx, "ip", host)
		if err != nil || len(addresses) == 0 {
			return netip.Addr{}, errors.New("peer endpoint DNS lookup failed")
		}
		return addresses[0].Unmap(), nil
	})
}

func parseProfileWithResolver(contents string, resolve func(string) (netip.Addr, error)) (tunnelInput, error) {
	var input tunnelInput
	if len(contents) == 0 || len(contents) > 1<<20 {
		return input, errors.New("profile size")
	}

	interfaceFields := map[string]string{}
	peers := make([]wireGuardPeer, 0, 4)
	section := ""
	scanner := bufio.NewScanner(strings.NewReader(contents))
	scanner.Buffer(make([]byte, 4096), 64<<10)
	for scanner.Scan() {
		line := strings.TrimSpace(scanner.Text())
		if line == "" || strings.HasPrefix(line, "#") || strings.HasPrefix(line, ";") {
			continue
		}
		if strings.HasPrefix(line, "[") && strings.HasSuffix(line, "]") {
			name := strings.ToLower(strings.TrimSpace(line[1 : len(line)-1]))
			switch name {
			case "interface":
				if section != "" || len(interfaceFields) != 0 {
					return input, errors.New("profile sections")
				}
				section = "interface"
			case "peer":
				if section == "" {
					return input, errors.New("profile sections")
				}
				peers = append(peers, wireGuardPeer{fields: map[string]string{}})
				if len(peers) > 256 {
					return input, errors.New("peer count")
				}
				section = "peer"
			default:
				return input, errors.New("profile section")
			}
			continue
		}
		key, value, found := strings.Cut(line, "=")
		if !found || section == "" {
			return input, errors.New("profile format")
		}
		key = strings.ToLower(strings.TrimSpace(key))
		value = strings.TrimSpace(strings.SplitN(value, "#", 2)[0])
		value = strings.TrimSpace(strings.SplitN(value, ";", 2)[0])
		fields := interfaceFields
		if section == "peer" {
			fields = peers[len(peers)-1].fields
		}
		if key == "" || value == "" {
			return input, errors.New("profile value")
		}
		if _, exists := fields[key]; exists {
			return input, errors.New("duplicate profile key")
		}
		fields[key] = value
	}
	if err := scanner.Err(); err != nil || len(interfaceFields) == 0 || len(peers) == 0 {
		return input, errors.New("profile format")
	}

	privateKey, err := uapiKey(interfaceFields["privatekey"])
	if err != nil {
		return input, errors.New("interface key")
	}
	if err := onlyKeys(interfaceFields, "privatekey", "address", "dns", "mtu", "listenport", "fwmark", "saveconfig"); err != nil {
		return input, err
	}
	addresses, err := profileAddresses(interfaceFields["address"])
	if err != nil {
		return input, errors.New("interface address")
	}
	input.Addresses = addresses
	if rawDNS := interfaceFields["dns"]; rawDNS != "" {
		for _, item := range splitCSV(rawDNS) {
			address, err := netip.ParseAddr(item)
			if err != nil || address.IsUnspecified() || address.IsMulticast() || address.IsLoopback() {
				return input, errors.New("DNS address")
			}
			input.DNS = append(input.DNS, address.String())
		}
	}
	if len(input.DNS) == 0 {
		return input, errors.New("profile DNS is required for private tunnel resolution")
	}
	input.MTU = 1280
	if value := interfaceFields["mtu"]; value != "" {
		mtu, err := strconv.Atoi(value)
		if err != nil || mtu < 1280 || mtu > 9000 {
			return input, errors.New("MTU")
		}
		input.MTU = mtu
	}
	if value := interfaceFields["listenport"]; value != "" {
		port, err := strconv.Atoi(value)
		if err != nil || port != 0 {
			return input, errors.New("listen port")
		}
	}
	if value := interfaceFields["fwmark"]; value != "" {
		mark, err := strconv.ParseUint(value, 0, 32)
		if err != nil || mark != 0 {
			return input, errors.New("fwmark")
		}
	}
	if value := interfaceFields["saveconfig"]; value != "" && !strings.EqualFold(value, "false") {
		return input, errors.New("save config")
	}

	var uapi strings.Builder
	uapi.WriteString("private_key=" + privateKey + "\nreplace_peers=true\n")
	for _, peer := range peers {
		fields := peer.fields
		publicKey, err := uapiKey(fields["publickey"])
		if err != nil {
			return input, errors.New("peer key")
		}
		if err := onlyKeys(fields, "publickey", "presharedkey", "allowedips", "endpoint", "persistentkeepalive"); err != nil {
			return input, err
		}
		uapi.WriteString("public_key=" + publicKey + "\n")
		if value := fields["presharedkey"]; value != "" {
			key, err := uapiKey(value)
			if err != nil {
				return input, errors.New("peer key")
			}
			uapi.WriteString("preshared_key=" + key + "\n")
		}
		endpoint := fields["endpoint"]
		if endpoint == "" {
			return input, errors.New("peer endpoint")
		}
		host, port, err := net.SplitHostPort(endpoint)
		if err != nil || strings.TrimSpace(host) == "" {
			return input, errors.New("peer endpoint")
		}
		portNumber, err := strconv.Atoi(port)
		if err != nil || portNumber < 1 || portNumber > 65535 {
			return input, errors.New("peer endpoint")
		}
		if resolve != nil {
			address, err := netip.ParseAddr(host)
			if err != nil {
				address, err = resolve(host)
				if err != nil || !address.IsValid() {
					return input, errors.New("peer endpoint DNS lookup failed")
				}
			}
			host = address.String()
		}
		uapi.WriteString("endpoint=" + net.JoinHostPort(host, strconv.Itoa(portNumber)) + "\n")
		allowedIPs := splitCSV(fields["allowedips"])
		if len(allowedIPs) == 0 {
			return input, errors.New("peer routes")
		}
		if value := fields["persistentkeepalive"]; value != "" {
			keepalive := 0
			var err error
			if !strings.EqualFold(value, "off") {
				keepalive, err = strconv.Atoi(value)
			}
			if err != nil || keepalive < 0 || keepalive > 65535 {
				return input, errors.New("peer keepalive")
			}
			uapi.WriteString("persistent_keepalive_interval=" + strconv.Itoa(keepalive) + "\n")
		}
		uapi.WriteString("replace_allowed_ips=true\n")
		for _, value := range allowedIPs {
			prefix, err := netip.ParsePrefix(value)
			if err != nil {
				return input, errors.New("peer route")
			}
			uapi.WriteString("allowed_ip=" + prefix.Masked().String() + "\n")
		}
	}
	input.UAPI = uapi.String()
	return input, nil
}

func onlyKeys(fields map[string]string, supported ...string) error {
	allowed := make(map[string]bool, len(supported))
	for _, key := range supported {
		allowed[key] = true
	}
	for key := range fields {
		if !allowed[key] {
			return errors.New("unsupported profile setting")
		}
	}
	return nil
}

func profileAddresses(value string) ([]string, error) {
	items := splitCSV(value)
	if len(items) == 0 || len(items) > 8 {
		return nil, errors.New("address count")
	}
	addresses := make([]string, 0, len(items))
	for _, item := range items {
		_, network, err := net.ParseCIDR(item)
		if err != nil {
			return nil, err
		}
		address, ok := netip.AddrFromSlice(network.IP)
		if !ok || address.IsUnspecified() || address.IsMulticast() || address.IsLoopback() {
			return nil, errors.New("address value")
		}
		addresses = append(addresses, address.Unmap().String())
	}
	return addresses, nil
}

func uapiKey(value string) (string, error) {
	decoded, err := base64.StdEncoding.DecodeString(value)
	if err != nil || len(decoded) != 32 {
		return "", errors.New("key format")
	}
	return hex.EncodeToString(decoded), nil
}

func splitCSV(value string) []string {
	if strings.TrimSpace(value) == "" {
		return nil
	}
	parts := strings.Split(value, ",")
	result := make([]string, 0, len(parts))
	for _, part := range parts {
		if trimmed := strings.TrimSpace(part); trimmed != "" {
			result = append(result, trimmed)
		}
	}
	return result
}
