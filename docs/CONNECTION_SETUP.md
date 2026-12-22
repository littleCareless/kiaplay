# Connection setup (Kia / HUMAX)

KiaPlay is a USB-first build for the Kia/HUMAX head unit. A USB data cable is
the default and recommended connection; wireless CarPlay is an explicit
opt-in for cars whose network hardware can carry it. Install the APK on the
head unit, not on the phone, and update the existing install without
uninstalling to preserve settings.

## USB (default)

1. Connect the unlocked iPhone to a head-unit USB data port with a data
   cable (not a charge-only cable).
2. Allow KiaPlay to access the USB device, and allow CarPlay on the iPhone
   when prompted.
3. Tap **Connect with USB**, or enable **Connect when KiaPlay opens** in
   Settings → Connection so KiaPlay waits for the USB iPhone. Bluetooth
   pairing and hotspot setup are not required for USB.

If the permission prompt never appears or USB detection stalls, check
Settings → Permissions first: it lists every permission KiaPlay needs in one
place, with the current state of each. Feature switches stay with their
features; the Permissions page only reports and grants access.

## Wireless (opt-in)

Wireless is off by default on this build and stays off until you turn it on
in the wireless setup. Two backends are offered; there is no Wi-Fi Direct
mode on the K5/HUMAX path, because the stock head unit has no usable Wi-Fi
Direct service for this. (On head units without Wi-Fi Direct, KiaPlay stops
a Wi-Fi Direct attempt at once with "This head unit does not support Wi-Fi
Direct." instead of retrying; that message is expected behaviour, not a
fault to chase on this car.)

- **USB network adapter / existing Wi-Fi** — the head unit and iPhone join
  the same reachable network, for example through a USB Wi-Fi adapter
  joined to a router or portable hotspot. A USB cellular modem that only
  gives the head unit internet cannot carry wireless CarPlay by itself.
  Save the network's exact name and password in the wireless setup; see
  [Existing Wi-Fi](EXISTING_WIFI.md). The network needs a password: an
  iPhone told to use an open network never opens the CarPlay connection.
- **Head-unit hotspot** — start the hotspot yourself in the car's or the
  USB adapter's settings, note its name and password exactly, and save
  those details in KiaPlay. Prefer 5 GHz if the adapter offers it. KiaPlay
  sends the details to the iPhone over Bluetooth, so you do not join the
  hotspot manually on the phone first. Use the head unit's hotspot, not
  the phone's Personal Hotspot.

There is no automatic hotspot start on this build: the "automatically turn
on the car hotspot" switch that other head units get is deliberately not
shown on the USB-first Kia setup, which keeps its own hotspot path. If the
hotspot is off, turn it on by hand before connecting. If you change the
hotspot name or password, update the saved details in KiaPlay too.

Keep Bluetooth and Wi-Fi on on the iPhone and pair it with the car's
Bluetooth first. When several iPhones are paired, use **Choose iPhone** to
pick yours; Settings → Connection → **Ask which iPhone** makes KiaPlay ask
before a wireless start when more than one iPhone is paired (a lone iPhone
connects without the question, a USB-plugged iPhone never triggers it, and
otherwise the last iPhone used connects after 8 s).

Settings → Connection → **Turn on Bluetooth automatically** is for head
units that turn Android Bluetooth off while the car sleeps. Whether a
HUMAX head unit lets an app turn Bluetooth on is not yet verified on a real
K5; if nothing happens, turn Bluetooth on in the car settings. Android 13
and newer need ADB for this.

## In-session settings

In CarPlay, swipe down with the configured number of fingers (default 3) to
open the quick settings menu. Opening or cancelling it keeps a healthy
session connected; save-and-reconnect applies edits, Back or X discards
them.

## When it does not connect

Work in this order; each step rules out a layer before you change settings:

1. **USB first.** If wireless fails, plug in USB. If USB also fails, the
   problem is not the wireless backend: check the cable/port, the USB
   permission prompt, and Settings → Permissions.
2. **Permissions.** Open Settings → Permissions and confirm the states
   there before retrying; a denied Nearby devices / Location permission
   stalls wireless setup silently on some firmware.
3. **Network.** For existing Wi-Fi, confirm head unit and iPhone are on the
   same password-protected network with client isolation off. For the
   head-unit hotspot, confirm the hotspot is actually on and the saved
   name/password match it exactly.
4. **iPhone choice.** With several paired phones, confirm **Choose
   iPhone** points at the phone in the car.
5. **Evidence.** Reproduce once and export a diagnostic report from
   Settings → Diagnostics while it is still connecting; see
   [Wireless diagnostics](WIRELESS_DIAGNOSTICS.md) for how to read it. Do
   not include your hotspot password in feedback.

Slow or stuttering picture/music on a weak head unit: try Settings →
Advanced → Video and audio → **Weak head-unit mode (experimental)**. It
lowers resolution, uses direct video output and the most stable music
buffer in one switch, and applies at the next connection. It was measured
upstream on a Ts7 head unit, not a K5; the effect on K5/HUMAX is
unverified, and turning it off undoes its changes.

Two more symptom-specific switches, both off unless the symptom matches:

- **CarPlay light/dark does not follow the day/night setting:** Settings →
  Display → **Tell the iPhone that CarPlay appearance is automatic
  (experimental)**. KiaPlay has declared automatic appearance since 0.2.16;
  if CarPlay ignores the day/night mode setting, turn this off. Applies at
  the next connection.
- **Music plays but CarPlay calls are silent:** Settings → Advanced → Video
  and audio → **Calls through the media output (experimental)** plays calls
  the way music plays, at media volume, from the next call. Leave it off if
  calls already have sound; it has no effect while car phone audio for
  CarPlay calls is on, and Android's call echo/noise reduction does not run
  in this mode.

For channel choice and smoothness measurements see
[Smooth wireless](SMOOTH_WIRELESS.md); note its numbers were measured
upstream on a different car and are not K5 results.
