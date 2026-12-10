# The watch and the computer

## How the watch reaches the computer

A watch has three ways: the phone's Bluetooth, which Wear OS uses on its own; Bluetooth LE
straight to the computer, when NIHIL there is on it and near; and Wi-Fi, which Wear OS brings up
when an app asks for it. The deck tries them in that order, and asks for Wi-Fi only when neither
of the others reaches the computer: it is the slowest to come up and the dearest on the
battery. When no Wi-Fi comes, it asks again half a minute later. It keeps one connection open
while it shows, as the computer keeps them, and lets the connection and the Wi-Fi go when it
closes.

Straight to the computer, there is nothing to pair in the watch's Bluetooth settings: it is
found by a UUID that changes with its address every 15 minutes, made from a key it gives only
to paired devices (from its pin, with a computer not updated), on the computer's clock as the
Date of its last answer said, and its LE channel (the PSM in its invitation, or in its answers)
carries the same TLS, checked by the same pin, and the same requests. The key comes with every
state, the deck's and the test's, and is kept from whichever comes. A device found is used
until its UUID changes; one that takes the channel and fails the pin, as anything near can
announce the UUID it heard, is passed over for three minutes, and a handshake cut short only
makes the watch look again. The watch asks
once for nearby devices, the first time the deck or the test opens with a computer that is on
Bluetooth. When the computer isn't near, the deck looks for it twice, then again only when a key
or the bezel asks.

## How the computer reaches the watch

Only through adb. The watch has no camera for the deck's QR, so `nihil watch` (or
`tools/watch invite` in a checkout) asks `nihil-deck pair --json` for what the QR holds (the
computer's addresses, the one-time code and the pin of its certificate) and hands it to the
watch with `content call`, through adb's stdin and never on a command line. The provider that
takes it ([`deck/ShellProvider.kt`](../app/src/main/java/com/nihilshell/wear/deck/ShellProvider.kt))
answers adb's shell and nothing else: a computer handed over by any app on the watch could be
anyone's. Wireless debugging's own pairing is what makes the shell the computer.

From there the watch pairs as the phone does
([`docs/deck.md`](https://github.com/poligle/Nihil-Shell/blob/nihil/docs/deck.md)): TLS that
trusts only the certificate of the pin, then the code, for a token of its own, kept encrypted
with a key that never leaves the Android Keystore. It tries the ways in the deck's order: the
default network, Bluetooth straight to the computer, then Wi-Fi asked for. A computer with no
address to give, on Bluetooth alone, pairs over Bluetooth, once Wear OS has asked for nearby
devices; with no address, the watch asks for no Wi-Fi to reach it.
To the computer it is one more device,
listed in Preferences, Devices, and forgotten there as a phone is. The watch is the deck of one
computer at a time: paired with another, or again with the same one, it tells the one before
to forget it (`POST /v1/unpair`), over the default network or Bluetooth straight to it, when
that one answers.

## The network test

<table>
<tr><td><b>Default network</b></td><td>Where Wear OS sends an app's traffic when the app doesn't say: with the phone near, its Bluetooth.</td></tr>
<tr><td><b>Bluetooth</b></td><td>Straight to the computer, when it is on Bluetooth: its rounds over LE channels, and its signal in dBm under them.</td></tr>
<tr><td><b>Speed</b></td><td>Over that channel, 256 KB from the computer (the number) and 256 KB to it (<i>Up</i>), in kbit/s.</td></tr>
<tr><td><b>Wi-Fi</b></td><td>Asked for, as Wear OS wants it for what Bluetooth can't carry. <i>Up in</i> is how long it took to come up.</td></tr>
<tr><td><b>mDNS</b></td><td>How long the computer's <code>_nihil-deck._tcp</code> takes to be found, and at what address.</td></tr>
<tr><td><b>Bezel or crown</b></td><td>The turns that reached the app: a crown, a rotating bezel and a touch bezel all come as the same scroll.</td></tr>
</table>

Each way gets three rounds, the middle one shown. A round opens a new connection, its TLS from
nothing as the deck's first tap has it, and asks for `/v1/hello` twice on it: **first** is TCP,
TLS and the first answer, what a first tap costs; **then** is the second answer, on a
connection already open. On top, one request with the token, `/v1/state`, with the computer's
own work in it.

Over Bluetooth the test looks for the computer once, as the deck does, and keeps how long that
took, its signal and its PHY; each round opens a new LE channel (**first** is the channel, TLS
and the first answer), and the last channel stays open for the state and the speed, measured
with the computer's `/v1/probe`, zeros down and up (a computer without it gives no speed). The
report from `tools/watch probe` also has the most a packet of the channel carries each way: a
channel of 27 bytes explains a slow one. Without permission for nearby devices, with the watch's
Bluetooth off, or with the computer not found, the row says which.
