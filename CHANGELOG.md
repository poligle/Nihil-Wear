# Changelog

## Unreleased

- Paired with another computer, or again with the same one, the watch tells the one before to
  forget it, over the default network or Bluetooth straight to it, when it answers: it was
  left with a token that worked for 90 days and the watch in its Devices.
- The network test measures Bluetooth straight to the computer, between the default network
  and Wi-Fi: how long one look takes to find it and its signal, three rounds on LE channels of
  their own, the state, and the speed down and up with the computer's /v1/probe (Nihil-Shell),
  in a Speed row under it. The report from tools/watch probe also has its PHY and the most a
  packet of the channel carries. The test asks for nearby devices with any computer on
  Bluetooth, not only one invited over Bluetooth alone.
- The watch calls things as the phone and the desktop do: Nothing playing, didn’t take it
  when the computer turns a key down, doesn’t answer over Bluetooth or Wi-Fi, and NIHIL light
  on the edge (Luz del borde de NIHIL) for its service in Accessibility. The README calls it a
  watch face and deck, not a launcher: Wear OS keeps its own.
- A computer on Bluetooth alone, with no address in its invitation, pairs: the watch took
  such an invitation for none, though the phone pairs with it. The watch pairs the way the
  deck reaches the computer, the default network, then Bluetooth straight to it, then Wi-Fi
  asked for, and with an invitation over Bluetooth alone Wear OS asks for nearby devices
  first. With no address Wi-Fi isn't asked for: not by the deck, not to pair, and in the test
  the default network and Wi-Fi say No address; a pairing over Bluetooth with nearby devices
  not allowed, or Bluetooth off, says so.
- Over Bluetooth the computer goes by a UUID that changes every 15 minutes with its address,
  made from a key it gives only to paired devices, inside TLS: whoever has seen it once no
  longer knows the laptop again. The watch keeps the key encrypted as the token, takes the
  computer's time from the Date of its answers, and looks for the UUID made from the pin only
  with a computer not updated. It takes the key from every state it gets, the deck's and the
  network test's, as the key changes when the computer forgets another device. The computer
  found was kept for good: after its address changed, each first try waited 6 s on an address
  gone, and anything near that announced the UUID and took the channel was tried again and
  again. It is used until its UUID changes now, and one that fails the pin is passed over for
  three minutes; a handshake cut short only sends the watch to look again.
- The face in ambient: the day stays readable, at 5.3:1 instead of 3:1, and the LED for what
  is unread is half lit instead of at full white in the same place for as long as something
  waits.
- TalkBack reads the watch: each app of the list, which a double tap opens and which comes to
  the middle when reached; in the deck, the computer and whether it answers, what plays, each
  key by its name, caffeine and night light as switches that say whether they are on, and the
  volume, which a swipe turns; the network test's report with what failed, said once it ends,
  and Measure again as its action. What goes wrong in the deck is said once, not at each poll.
  With the framework's own node provider, no AndroidX.
- Animations follow the system's animation scale: the list's steps and snaps, the test's run
  of light and the light on the edge. With animations off nothing moves, and the light on the
  edge stays lit as long as it would have run.
- A quick turn of the crown or the bezel no longer loses a step: each goes one row on from
  where the last one was going.
- Keys and rows are at least 48 dp to the touch: the deck's keys each take their share of
  their row, the one in the middle 48 dp across, the three under the volume larger and further
  apart, and each row of the list is 48 dp, so a small watch shows fewer of them. Nothing in
  the list is drawn or opened under the time.
- The list steps down the greys row by row, ink, dim, muted and faint, instead of fading, and
  only the rows still at 4.5:1 or more open.
- The network test follows the round screen: each row as wide as the screen is where it
  shows, all four rows in sight as it opens, and a LED on the right edge that says where it
  stands while there is more, as in the list.
- No line that only explains: the network test no longer says to tap or to turn.
- The watch's greys are the desktop's again: muted is #858585, and faint, code, the sizes of
  text and dots, the radii, the spacing and the desktop's curve are in `ui/Nihil.kt`, which the
  renders of `tools/screens.py` now read. The list's steps of the bezel and its snaps follow
  that curve.
- Text follows the watch's font size, and never goes under 12 sp where it has to be read or
  10 sp for the rest: on a small watch the deck's artist and Muted, the network test's
  milliseconds, details and failures and the list's notes were 7 to 9 dp. What went wrong in
  the network test takes two lines instead of being cut.
- The red LED goes before what went wrong, in the deck and the network test, and the
  computer's name is in ink while it doesn't answer. The deck's LEDs follow a square screen's
  edge, as the test's and the light's do. In the list, the computer's LED is grey: there it
  doesn't say whether it answers.
- The volume as each language writes it, 50% in English and 50 % in Spanish, its number in
  dots and its unit in Space Mono; with no volume, a dash, as in the test. The test's details
  start with a capital and its messages end without a full stop.
- The time is written alike in the list and on the face, with no leading zero and no AM or
  PM, and the face's date is a size up, 12 dp on the smallest watch.
- `tools/watch` finds the watch with the phone listed first on adb too; adds NIHIL's light to
  the accessibility services already on without breaking a name with a `$` in it; hands the
  invitation over through adb's stdin, off every command line; and `tools/watch pair` lets adb
  ask for the code.
- Not paired, the watch says so and no more, and Home points to `nihil watch`, which the
  computer has, instead of `tools/watch invite`, which only a checkout has.
- The network test keeps the screen on only while it measures, and runs one test at a time
  even when its screen is made again mid-test. Each round's TLS starts from nothing, as a
  first tap's does, instead of resuming the round before. Only adb's shell and NIHIL itself
  open it, and its last report stays out of backups and transfers to a new watch.
- Wi-Fi for the deck: when none comes in time it is asked for again half a minute later, and
  when it goes and comes back the deck follows the new one, both without leaving the screen.
- The deck asks for the computer's state one request at a time, the next once this one is
  answered, and lets go of a tap that waited too long behind it: away from the computer, a turn
  of the bezel no longer arrives in a burst when it comes back. Once the deck closes nothing
  more goes out. A key whose answer was lost isn't sent again, so caffeine and night light
  don't undo themselves; only a request that never reached the computer is.
- Away from the computer, the deck looks for it over Bluetooth LE twice, then again only when a
  key or the bezel asks.
- A TLS handshake has 9 s in all, over a network or Bluetooth, however slowly the other side
  answers: before the pin is checked it could be anyone.
- An answer without a length to trust, or in chunks, is an error, never an empty body.
- When the computer doesn't allow the pairing, the watch says so, instead of that it doesn't
  answer.
- The deck straight to the computer over Bluetooth LE, when the default network doesn't reach
  it and before asking for Wi-Fi: found by the UUID its pin makes, a channel to it (L2CAP) on
  the PSM its invitation or its state gives, with the same TLS, pinned the same, and the same
  requests (`deck/Bluetooth.kt`, `core/Tls.kt`). Nothing to pair in the watch's settings; Wear
  OS asks once for nearby devices. It needs NIHIL on the computer with **Without a network,
  over Bluetooth** on.
- Releases: a tag builds and signs NIHIL and its watch face and publishes both with
  `SHA256SUMS` (`RELEASING.md`), which `nihil watch` on the computer installs: it finds the
  watch's Wireless debugging on the network, so only its code is typed, and invites it.
- NIHIL's watch face, in Watch Face Format 1: the time in dots, sixty LEDs round the edge with
  the seconds lit, the battery as ten LEDs, red at 15 % or less, and a LED for what is unread.
  A tap on the time opens NIHIL. Drawn by `tools/watchface.py`, its own APK.
- Home: the computer's deck, the watch's apps and the network test in a list the bezel or the
  crown turns, with a tick for each; the one in the middle lit in ink, the rest grey.
- The deck: the computer's music and its keys, its volume on the bezel or the crown and round
  the edge, its caffeine, night light and lock. Over the default network, or Wi-Fi asked for
  when that doesn't reach the computer, let go when the deck closes.
- The light on the edge, as on the desktop and the phone: once round for a notification,
  twice in red for a call, an alarm or a battery at 15, 10 or 5 %, two lights climbing for the
  charger; over any screen with notification access and the accessibility service, which
  `tools/watch halo` grants over adb. NIHIL only looks at which app posted and its category.
- The bezel or the crown moves the list one app a click, never two.
- Caffeine and night light are lit in ink while they are on, with no LED under them.
- `tools/watch install` puts NIHIL and its watch face on the watch; the version of both is in
  `gradle.properties`.
- The first screen: a network test, for the deck the watch will be. It measures how the
  watch reaches the computer over the default network (on most watches, the phone's
  Bluetooth) and over Wi-Fi asked for, each with a new connection and again on the same one,
  and a request with the token on top; and how long mDNS takes to find the computer. Light
  runs round the screen's edge while it measures; each way has its LED, ink when it answered
  and red when it failed, and its milliseconds in dots.
- The watch pairs with NIHIL on the computer as the phone does, with the code and the pin of
  the computer's QR, handed over by adb instead of a camera (`tools/watch invite`). Only
  adb's shell can hand them over.
- `tools/watch`: adb's Wireless debugging paired and connected, the debug build installed,
  the watch invited, the test run and printed, and the watch and the computer forgetting
  each other.
- The bezel or the crown: the test counts the turns that reach it, a touch bezel included.
- NIHIL's icon on the watch: a watch in dots, as the phone wears the Android robot and the
  desktop the NixOS snowflake.
