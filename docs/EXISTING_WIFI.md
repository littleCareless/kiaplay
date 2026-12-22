# Existing Wi-Fi / Same LAN

On the K5/HUMAX build this is the **USB network adapter / existing Wi-Fi**
wireless backend: the head unit joins a network through its USB Wi-Fi adapter
(USB remains the default connection; wireless is opt-in, see
[Connection setup](CONNECTION_SETUP.md)). Connect the head unit and iPhone to
the same third-party router or portable Wi-Fi in system settings, select that
backend in the wireless setup, enter the exact SSID and WPA2 password, and
save. Keep Bluetooth enabled and the iPhone paired with the car, then start
wireless CarPlay as usual.

The network needs a password. Upstream testing (not a K5 result) found that
an iPhone told to use an open network never opens the CarPlay connection:
every attempt ended in the first-TCP timeout with the iPhone already joined,
while the same router on WPA2-Personal connected within seconds. So do not
leave the password empty expecting an open network to work; put a WPA2
password on the router/hotspot instead. KiaPlay stops the attempt early
with that reason — an empty saved password, or a network Android reports
as open — instead of retrying into a connection timeout.

Use WPA2-Personal or WPA2/WPA3 mixed mode. WPA3-only, enterprise authentication and
captive portals are outside this mode’s current scope. Both clients must be able to
communicate; allow multicast DNS for service discovery. Prefer 5 GHz when supported.

KiaPlay attaches to the existing connection without creating an AP, joining another
network or changing the default route. The router supplies Internet access.
Existing Wi-Fi credentials are stored separately from car-hotspot settings.
Android cannot expose saved passwords to ordinary apps, so the password is entered
manually. A readable live SSID must match the saved name. The manager tries station
WifiInfo when the network capabilities snapshot hides that name; if both snapshots
hide it, verify the manual configuration in Android settings. Precise location
permission and enabled system location can make network details readable, but are
not required merely to start this mode or tied to optional GPS reporting.

## Implementation

`ExistingWifiManager` implements the wireless backend contract. It selects the single
non-VPN Wi-Fi Network, obtains its interface and addresses from LinkProperties, and
reads channel information from WifiInfo. Internet validation is not required for LAN
communication. Ambiguous Wi-Fi connections and observable configuration mismatches
fail with a configuration error.

The bootstrap endpoint prefers a scoped link-local IPv6 address, falling back to IPv4.
Existing Wi-Fi also retains the other usable address family for discovery and TCP.
Each family has a JmDNS registry and a listener bound to the same selected interface
and port. Port fallback is shared and partially bound listeners are cleaned up.
Discovery probes use a matching source family and local IPv6 interface scope.
JmDNS `getInetAddress()` identifies the registry family; deprecated `getInterface()`
can return another address of the same Android interface. TXT feature bits share the
same source as AirPlay `/info`.

The existing Bluetooth/iAP2 sequence is reused: 0x5703 carries network credentials,
and 0x4301 carries the selected endpoint without a local scope suffix. A readable AP
BSSID is an optional 0x5703 hint, separate from the receiver’s AirPlay identity. Unknown,
placeholder, zero, multicast or malformed AP addresses are omitted. The P2P and car
hotspot backends retain their existing single-address defaults and bootstrap behavior.

Network loss or a change to either selected address restarts the wireless session.
Closing the backend unregisters its callback without disconnecting Wi-Fi. Saved
automatic car-hotspot startup applies only to car-hotspot mode.

Related work: [PR #22](https://github.com/shihabal3amri/DiPlay/pull/22) also implements
external Wi-Fi within an Android 7 port. This feature uses the current architecture
without importing that port or its system network modifications.

## Validation

Tests cover station selection, redacted network information, manual configuration,
address scope and family selection, callback cleanup, settings persistence, dual-family
publication/listening, port fallback, mode transitions and bootstrap encoding. Existing
P2P and hotspot tests run alongside them.

Upstream hardware evidence (not a K5 result): a contributor reports a successful
clean install of the final implementation on a 2022 BYD Han DM-i with DiLink 4.0 /
Android 10 (API 29), firmware 21.1.21.2401160.1, where Same LAN entered CarPlay
with no issues noticed during use. That validates that setup; it does not
establish compatibility with the K5/HUMAX head unit, every iOS version or every
router, and the K5 USB-adapter path still needs its own real-car check.
WPA2/WPA3 mixed networks have not been separately validated on hardware; open
networks are expected not to work at all (see the top of this document).
For a device check, confirm that both devices keep the existing Wi-Fi connection,
CarPlay starts, and the iPhone can use online services. For failures, save one diagnostic
report with the attempt time and the iPhone’s actual Wi-Fi connection. An absence of
Bonjour control-service events alone does not prove that CarPlay discovery failed.

## Builds

A source-only debug APK omits runtime accessory authentication. Use the existing
`:mobile:assembleStandaloneDebug` task with the explicit external assets described in
[BUILD.md](BUILD.md), following [SECURITY.md](../SECURITY.md). Authentication inputs and
Android signing material must remain outside Git. The app signing key is separate
from the CarPlay accessory identity.
