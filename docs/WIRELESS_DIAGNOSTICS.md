# Wireless startup diagnostics

On the K5/HUMAX build wireless is opt-in (USB is the default; see
[Connection setup](CONNECTION_SETUP.md)), and the two wireless backends are
the manually started head-unit hotspot and existing Wi-Fi through a USB
network adapter. Before reading logs, rule out the simple layers: hotspot
actually on with saved name/password matching, both devices on the same
password-protected network for existing Wi-Fi, Settings → Permissions
states granted, and the intended iPhone selected with **Choose iPhone**.

When a wireless connection stalls, reproduce it once and export KiaPlay's diagnostic report (Settings → Diagnostics) while it is still connecting. Startup observations are emitted immediately after Bonjour starts, every ten seconds, and at session activation or teardown. They observe the connection without changing its address family, handshake, timeouts or retries.

The report includes:

| Field or event | Meaning |
| --- | --- |
| `authenticated`, `wifiConfigs`, `startRequests` | Completed Bluetooth authentication and sent Wi-Fi/start-session messages. Sending does not prove the iPhone accepted the configuration. |
| `ipv4Usable`, `ipv6LinkLocal`, `ipv6Scoped` | Addresses currently available on the hotspot interface; address literals are omitted. |
| `wireless endpoint` | Address count, chosen family, the families offered in order (`families=`), actual listener port, channel and security sent in the wireless start request. `offerAll=true` means **Send the iPhone both IPv4 and IPv6 addresses (experimental)** (Settings → Advanced → Connection (experimental)) was on for this attempt, so whoever reads the report can tell an opted-in start from the default one; more than one family in `families=` likewise means that experimental setting is on. A single family with `offerAll=true` means KiaPlay had only one address to offer. That setting is not confirmed on any car yet: if wireless stops connecting with it on, turn it off. |
| `wireless address family` | The family that carried a session (`proven=`), and after a failed attempt the family the next one publishes (`flip` or `kept`) with the cause. `flip skipped`: nothing to choose, because the hotspot has one family or the iPhone came over the one that was not published. |
| `p2pGroup`, `sameGroup`, `reportedP2pClients` | Android's current P2P group and client-list observations. A callback timeout or inaccessible API is recorded explicitly. |
| `bonjourAdded`, `bonjourResolved`, `bonjourAddressMismatch` | Discovered CarPlay control services, resolved endpoints, and endpoints without an address matching the selected listener family. Zeros indicate no observed service events; they do not prove no multicast packets arrived. |
| `control probe stage` | Attempt to connect to the iPhone's control endpoint, established TCP, and sent `/connect` request. |
| `control probe failed after` | Last completed probe stage and exception class for each failed attempt. Exception messages and endpoint identities are omitted. |
| `connectProbe2xx`, `lastProbe` | Successful HTTP response count and latest probe outcome. |
| `airplay TCP accepted`, `tcpAccepted` | Incoming TCP reached DiPlay's AirPlay listener. This alone does not prove CarPlay negotiation succeeded or identify the peer as the selected iPhone. |
| `airplay control request/response` | Fixed method/route category, byte counts and response status for protocol negotiation. Payloads, headers, query strings and unknown path values are omitted. Frequent feedback/command traffic is excluded. |
| `iap2 availability` | Decoded wired/wireless/theme availability flags, without transport identifiers. Malformed metadata is logged without changing the existing reply behavior. |
| `sessionActive`, `waitingFor` | Whether AirPlay established a session and the next startup milestone still missing. |

## Interpreting an incomplete connection

- Authentication and start messages, with zero Bonjour resolution and zero AirPlay TCP: inspect Wi-Fi association, multicast discovery and selected address-family reachability. These logs do not distinguish those causes conclusively.
- Resolved control endpoint, followed by `CONNECTING` failure: inspect TCP reachability and source-interface/address-family binding.
- `REQUEST_SENT`, followed by a response timeout: TCP worked, but the control endpoint did not return a usable response in time.
- Incoming AirPlay TCP, followed by an authentication or SETUP error: use the safe request/response milestones to identify the failing protocol exchange.

After a requested Bluetooth handoff, the 45-second watchdog requires a rendered
video frame before preserving a session whose tunneled iAP2 channel never became
ready. Session establishment alone can also occur with a black screen and does
not prevent timeout recovery. The watchdog firing is logged as
`wireless handoff timed out waiting for tunnel iAP2 readiness` before either
outcome. A proven video fallback logs
`wireless handoff fallback after rendered video`, keeps the Bluetooth bootstrap
(it is then the only iAP2 channel, carrying NowPlaying, route guidance and call
updates; it is released only if the tunnel becomes ready later) and reports
`STEP handoff/fallback`, explicitly recording that tunneled iAP2 is
unavailable; `STEP handoff/complete` remains reserved for the normal
tunnel-ready path. The fallback does not confirm the connection in saved history
without the existing authenticated-tunnel proof.

Not covered in this build: a session hidden behind another app, where no frame
can render, is not kept on audio/video evidence alone and still times out.
Bring CarPlay to the front during the first connection, or reconnect.

## Association limits

Wireless CarPlay's local Wi-Fi transport can coexist with cellular internet. A missing Wi-Fi indicator/checkmark is not proof of failed association, and manually joining the hotspot is not required for normal CarPlay.

The public Android P2P client list may omit legacy Wi-Fi stations. Therefore the report explicitly keeps `association=unknown` and `legacyClients=not_exposed`, even when the list is empty. Manual and local-only hotspots report `association=not_exposed`. Conclusive association or raw multicast diagnosis may still need device-side AP diagnostics or a packet capture supplied separately; this logger does not claim to capture packets.

All new report events use counts, fixed categories and exception classes. The existing credential/payload redaction remains enabled.
