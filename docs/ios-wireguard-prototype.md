# iOS WireGuard userspace prototype

This prototype runs WireGuard inside Nuvio and routes selected Nuvio requests through an authenticated HTTP/CONNECT proxy bound to \`127.0.0.1\`. It does not install a system VPN configuration or claim to protect the iPhone's other traffic.

## Routed requests

- \`LiveTvFiles.download\` carries M3U and XMLTV refresh requests through an authenticated loopback POST when protection is active. Xtream API calls use the same route. Go reads the target URL from the body, creates a fresh GET over the WireGuard refresh transport, validates HTTPS certificates, follows redirects within the tunnel, and streams the result. HTTPS downgrades are blocked.
- libmpv HTTP(S) playback, audio tracks, and remote HTTP(S) subtitles use FFmpeg's \`lavf://\` protocol with the authenticated local proxy. Local media files remain local. Unsupported remote schemes fail closed while protection is requested.
- Player HTTPS uses CONNECT. The local proxy forwards the encrypted TLS stream without terminating TLS, so certificate validation, redirects, media segments, and byte ranges remain end-to-end with the origin.
- HTTP refresh requests use the same WireGuard netstack. Refresh requests use a longer response-header timeout. The loopback bearer token stays local.
- Requests whose URL or CONNECT host are loopback are rejected on iOS. The iOS backend does not use the shared proxy's local-network direct bypass.

The profile reader accepts a self-contained WireGuard \`.conf\` subset: one \`[Interface]\` with a private key, interface address, and DNS address; and one or more \`[Peer]\` sections with public keys, endpoints, and allowed IP prefixes. Persistent keepalive is optional. DNS is required so hostname lookups for routed requests stay in the userspace tunnel. Nonzero listen ports, nonzero fwmarks, save-config, hooks, includes, and unknown settings are rejected. Import is offline. On each connection attempt, the system resolver looks up peer hostnames before the tunnel is up. The first returned IP is used for each peer. Numeric endpoints skip DNS. Lookups share a ten-second timeout and failure stops startup without displaying the hostname.

Profile contents are stored in Keychain with \`WhenUnlockedThisDeviceOnly\` accessibility. UserDefaults stores profile IDs and verification preferences, not private keys. The app exposes manual connect/disconnect and an opt-in foreground auto-connect toggle; the userspace tunnel is stopped when the app enters the background.

## Egress and controlled-origin checks

The tunneled IP check sends an HTTPS GET through the Go WireGuard netstack to the configured echo endpoint. The endpoint must return only a raw IPv4 or IPv6 address, with a 200 response and a small body. Redirects and URL user information are rejected. An expected IP can be compared in canonical IP form.

Direct comparison is off by default. When enabled, Nuvio makes one separate ephemeral URLSession request without the WireGuard proxy and does not follow redirects. This reveals the direct network's egress IP to the selected echo endpoint.

For synthetic path checks, configure an HTTPS test origin you control, then set matching M3U, XMLTV, and player URLs on that origin. Each URL must contain \`{run_id}\` in its path or query. Nuvio inserts a fresh identifier, confirms the HTTPS origin, and runs:

1. M3U through the normal iOS playlist download path, then removes the temporary file.
2. XMLTV through the normal iOS file download path, then removes the temporary file.
3. A headless libmpv load using the same FFmpeg protocol and authenticated proxy settings as playback.

Use a valid synthetic M3U, XMLTV document, and small MP4 or HLS asset. Correlate the displayed run ID with the request path in the controlled origin's access log. Avoid credentials and authorization headers on these synthetic endpoints. The app's libmpv diagnostics redact URLs and authorization/cookie headers; Go's WireGuard and proxy error logs are disabled.

## Outside this prototype

The route does not cover backend/API calls outside the listed Live TV paths, artwork and metadata requests, Safari, other apps, iOS system services, arbitrary sockets, UDP media, RTSP, or background transfers. Nuvio's WireGuard UDP packets themselves use the current network to reach the configured peer. Peer-hostname DNS resolution occurs before tunnel startup. Split-tunnel profiles only reach destinations included in their \`AllowedIPs\`; an uncovered route fails closed.

The Linux source checkout cannot produce an iPhone IPA. Build and exercise an exact iPhone artifact on the repository's macOS Xcode 27 workflow after selecting a revision and incrementing \`CURRENT_PROJECT_VERSION\` once for that candidate. On-device egress and origin-log checks are required to confirm the configured route on the target iPhone.

## VPN account sync

Enable Live TV Setup Sync and include VPN profiles in sharing settings. In Settings → In-app VPN, enable **Sync WireGuard profiles**, **Sync OpenVPN profiles**, or both and tap **Sync now**. Each switch covers all profiles of that protocol on this installation. OpenVPN starts off even if WireGuard sync was already enabled. Signing into another account requires fresh consent. Turning sync off leaves existing account and device copies in place.

The account service receives the portable configuration including private keys and any saved OpenVPN username and password over HTTPS. This feature adds no end-to-end encryption. The iOS exporter does not read Keychain profiles for Drive or file backups. The local sync baseline stores IDs and fingerprints. Auto-connect and diagnostics stay local. A change to the selected target disables auto-connect and waits for disconnection if protection is active.

First sync combines different profile IDs. The account version wins simultaneous edits to the same ID. Removing a previously synced profile can remove it on other devices. Excluded protocols retain their local and account copies. OpenVPN uses the Android inline auth-user-pass format. Login-based profiles must include saved credentials. An unsupported profile pauses the local import.

For device verification, use disposable compatible profiles on two devices. Confirm first sync keeps both, then change the selection and remove a synced profile. Check the other device after each sync, including removal of the last profile. Verify an active tunnel stays unchanged when its profile changes remotely. Disconnect and sync again to apply the change. Confirm a device with sync off retains its local profiles.

## OpenVPN 3 profiles

Use **Settings → In-app VPN → Import .conf or .ovpn profile** with a self-contained UTF-8 `.ovpn` file. Include an inline CA and either an inline client certificate and unencrypted private key or username/password authentication. For profiles requesting login, enter the VPN credentials and save before connecting. The app stores these details together in Keychain. Disconnect and reimport to replace a login.

This first version uses the pinned OpenVPN 3 core, Asio, mbed TLS and LZ4 revisions in `vpn-android/openvpn/CMakeLists.txt`. The iPhone app requires a layer 3 tunnel with a usable address and DNS server. It does not launch OpenVPN 2, load external files, handle interactive challenges or support TAP. Import alone does not prove compatibility with the VPN server.

The core exchanges raw IP packets over a private datagram socket pair with the Go network stack. No system tunnel is created. The existing authenticated loopback proxy, protected routes, background shutdown and explicit disconnect policy apply to both protocols. A successful engine connection and tunneled HTTPS probe are required before protected traffic is marked ready.

For device verification, use a controlled VPN endpoint. Check the tunnel IP, then match playlist, guide and playback run IDs against the HTTPS test origin. Interrupt the VPN server while leaving internet access available. Confirm protected requests stop without the direct address appearing at the origin. Check background and foreground behavior and switch back to WireGuard. With only WireGuard sync on, verify the local OpenVPN login and selection remain unchanged. Then enable OpenVPN sync on both devices and check that a disposable login and certificate profile each restore and connect. Repeat with WireGuard sync off.
