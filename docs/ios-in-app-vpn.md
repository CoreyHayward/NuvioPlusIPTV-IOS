# iOS in-app VPN

Nuvio runs WireGuard or OpenVPN 3 in process and routes selected Nuvio requests through an authenticated HTTP/CONNECT proxy bound to `127.0.0.1`. It does not install a system VPN configuration or claim to protect the iPhone's other traffic.

## Quick setup

Open **Settings → In-app VPN**, import a WireGuard configuration, OpenVPN profile or certificate ZIP, then select the saved profile and tap **Connect**. Under **IP check and diagnostics**, tap **Check tunneled IP**. If a temporary test service has expired, tap **Restore default IP service** and run the check again.

## Routed requests

- `LiveTvFiles.download` carries M3U and XMLTV refresh requests through an authenticated loopback POST when protection is active. Xtream API calls use the same route. Go reads the target URL from the body, creates a fresh GET, validates HTTPS certificates, reevaluates routing on every redirect and streams the result. HTTPS downgrades are blocked.
- libmpv HTTP(S) playback, audio tracks, and remote HTTP(S) subtitles use FFmpeg's `lavf://` protocol with the authenticated local proxy. Local media files remain local. Unsupported remote schemes fail closed while protection is requested.
- Player HTTPS uses CONNECT. The local proxy forwards the encrypted TLS stream without terminating TLS, so certificate validation, redirects, media segments, and byte ranges remain end-to-end with the origin.
- Protected refresh requests use the same private network stack. Refresh requests use a longer response-header timeout. The loopback bearer token stays local.
- Requests whose URL or CONNECT host are loopback are rejected on iOS. The optional LAN bypass applies only to private IP literals on an active, directly attached Wi-Fi or Ethernet subnet. Hostnames are never resolved directly to decide LAN eligibility.

The profile reader accepts a self-contained WireGuard `.conf` subset: one `[Interface]` with a private key, interface address, and DNS address; and one or more `[Peer]` sections with public keys, endpoints, and allowed IP prefixes. Persistent keepalive is optional. DNS is required so hostname lookups for routed requests stay in the userspace tunnel. Nonzero listen ports, nonzero fwmarks, save-config, hooks, includes, and unknown settings are rejected. Import is offline. On each connection attempt, the system resolver looks up peer hostnames before the tunnel is up. The first returned IP is used for each peer. Numeric endpoints skip DNS. Lookups share a ten-second timeout and failure stops startup without displaying the hostname.

Profile contents are stored in Keychain with `WhenUnlockedThisDeviceOnly` accessibility. UserDefaults stores profile IDs and verification preferences, not private keys. The tunnel stops when Nuvio enters the background, except during an eligible Picture-in-Picture handoff or active PiP session. If PiP fails to start or closes while the app is backgrounded, the tunnel shuts down. This is still an in-app VPN; it does not protect other apps or background downloads.

## Protection settings

Choose shared settings or a separate selection and mode for the active Nuvio user. The saved VPN list is shared. Disconnect to change the active settings. Off allows manual connection with both protocols protected. Automatic modes connect immediately and on foreground entry. HTTP only sends HTTPS directly through the proxy. HTTP + HTTPS sends both through the tunnel. The app still requires a verified session before opening protected paths. The IP check always uses the tunnel. Counters show tunnel traffic for the current connection.

LAN bypass stays on this device. A user with separate settings can change it independently. Selecting the shared settings again removes the override.

## Egress and controlled-origin checks

The tunneled IP check sends an HTTPS GET through the private VPN stack to the configured echo endpoint. The endpoint must return only a raw IPv4 or IPv6 address, with a 200 response and a small body. Redirects and URL user information are rejected. An expected IP can be compared in canonical IP form.

Direct comparison is off by default. When enabled, Nuvio makes one separate ephemeral URLSession request without the VPN proxy and does not follow redirects. This reveals the direct network's egress IP to the selected echo endpoint.

For synthetic path checks, configure an HTTPS test origin you control, then set matching M3U, XMLTV, and player URLs on that origin. Each URL must contain `{run_id}` in its path or query. Nuvio inserts a fresh identifier, confirms the HTTPS origin, and runs:

1. M3U through the normal iOS playlist download path, then removes the temporary file.
2. XMLTV through the normal iOS file download path, then removes the temporary file.
3. A headless libmpv load using the same FFmpeg protocol and authenticated proxy settings as playback.

Use a valid synthetic M3U, XMLTV document, and small MP4 or HLS asset. Correlate the displayed run ID with the request path in the controlled origin's access log. Avoid credentials and authorization headers on these synthetic endpoints. The app's libmpv diagnostics redact URLs and authorization/cookie headers; Go's WireGuard and proxy error logs are disabled.

## Traffic outside the VPN

The route does not cover backend/API calls outside the listed Live TV paths, artwork and metadata requests, Safari, other apps, iOS system services, arbitrary sockets, UDP media, RTSP, or background transfers. Downloads managed by the iOS background URLSession use the device’s normal network route. Nuvio's WireGuard UDP packets themselves use the current network to reach the configured peer. Peer-hostname DNS resolution occurs before tunnel startup. Split-tunnel profiles only reach destinations included in their `AllowedIPs`; an uncovered route fails closed.

The Linux source checkout cannot produce an iPhone IPA. Build and exercise an exact iPhone artifact on the repository's macOS Xcode 27 workflow after selecting a revision and incrementing `CURRENT_PROJECT_VERSION` once for that candidate. On-device egress and origin-log checks are required to confirm the configured route on the target iPhone.

## VPN account sync

Enable Live TV Setup Sync and turn on **VPN profiles and protection** from In-app VPN or Setup Sync. The same switch covers both protocols, saved logins, selection and automatic mode for shared and per-user settings. Upgrading from the individual switches or changing accounts requires fresh consent. Turning sync off leaves existing copies in place.

The account service receives portable configurations, private keys and any saved OpenVPN username and password over HTTPS. This feature adds no end-to-end encryption. File and Drive exporters do not read these Keychain profiles. The local sync baseline stores IDs, fingerprints and protection settings. Diagnostics and LAN bypass stay local. Android full-app mode is preserved in the account and mapped to HTTP + HTTPS on iOS.

First sync combines different profile IDs. The account version wins simultaneous edits to the same ID. Removing a synced profile can remove it on other devices. OpenVPN uses the Android inline auth-user-pass format. Login-based profiles must include saved credentials. An unsupported profile or active tunnel change pauses local import.

For device verification, use disposable compatible profiles on two devices. Confirm first sync keeps both, then change the selection and remove a synced profile. Check the other device after each sync, including removal of the last profile. Verify an active tunnel stays unchanged when its profile changes remotely. Disconnect and sync again to apply the change. Confirm a device with sync off retains its local profiles.

## OpenVPN 3 profiles

Use **Settings → In-app VPN → Import .conf, .ovpn or .zip** with a self-contained UTF-8 `.ovpn` file. Include an inline CA and either an inline client certificate and unencrypted private key or username/password authentication. For profiles requesting login, enter the VPN credentials and save before connecting. The app stores these details together in Keychain. Disconnect and use **Edit login** to replace a saved username and password. ZIP imports accept one .ovpn plus referenced text certificates and keys in the same directory or subdirectories. The importer reads up to 64 entries in memory with 1 MiB limits on the archive, expanded data and combined profile.

This first version uses the pinned OpenVPN 3 core, Asio, mbed TLS and LZ4 revisions in `vpn-android/openvpn/CMakeLists.txt`. The iPhone app requires a layer 3 tunnel with a usable address and DNS server. It does not launch OpenVPN 2, load external files, handle interactive challenges or support TAP. Import alone does not prove compatibility with the VPN server.

The core exchanges raw IP packets over a private datagram socket pair with the Go network stack. No system tunnel is created. The existing authenticated loopback proxy, protected routes, PiP-scoped background lifetime and explicit disconnect policy apply to both protocols. A successful engine connection and tunneled HTTPS probe are required before protected traffic is marked ready.

For device verification, use a controlled VPN endpoint. Check the tunnel IP, then match playlist, guide and playback run IDs against the HTTPS test origin. Interrupt the VPN server while leaving internet access available. Confirm protected requests stop without the direct address appearing at the origin. Check ordinary background and foreground behavior, active PiP (including pause/resume and closing the floating window), and an actual tunnel interruption during PiP. Confirm the protected origin never sees direct egress in HTTP + HTTPS mode. Repeat for WireGuard and OpenVPN. Verify the shared sync control on two devices with disposable profiles. Change the mode on one Nuvio user, confirm another user keeps its settings and remove the override. Verify the updated login connects. Check that LAN bypass and diagnostic endpoints stay local.


### Manual Picture-in-Picture

The iOS playback toolbar offers Picture-in-Picture when the native MPV player is ready.
Tap it to continue watching while navigating Nuvio. The native player host remains
mounted across tabs; expanding the system PiP window restores that exact host.
Closing PiP ends the minimized playback session; opening another player or switching
profile retires the previous session. If AVKit cannot start PiP, the inline player remains
visible. Automatic PiP on background remains available.

Before merging, test on a real iPhone with the VPN off, WireGuard, and OpenVPN:
- Start from Live TV and a VOD title. Browse Home, Sports, Guide, and Search while PiP is playing.
- Pause/play in PiP, expand back into the same stream and position, minimize again, and close using X.
- Background the app while manually minimized, return to Nuvio, then expand. Automatic background PiP should still restore inline.
- Start a different stream, enter multiview, or switch profile while minimized; the old audio, player, and PiP window must terminate.
- Confirm portrait navigation is usable while minimized and landscape/brightness/controls restore on expansion.
- Interrupt the VPN during PiP and confirm the original protected route never falls back to direct egress.
