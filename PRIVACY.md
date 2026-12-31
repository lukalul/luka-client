# What luka connects to

luka has no analytics or tracking. It connects to these places, and only for these reasons:

| Where | Why |
|---|---|
| client.luka.wtf | The signed list of what to install, luka's own mods and the Vulkan renderer |
| api.luka.wtf | Luka Online: friends and the luka icon over other luka players (see below, and you can switch it off). Also, with no switch: a crash report when luka fails (see below); and logs, only when you press SEND LOGS (see below) |
| Mojang (minecraft.net, mojang.com) | Minecraft itself, its assets, and joining online-mode servers |
| Microsoft (microsoft.com, xboxlive.com) | Signing in, only if you choose a Microsoft account |
| OptiFine (s.optifine.net) | Capes of players who have an OptiFine cape. It is asked with the names of the players you see, over an unencrypted connection. Switch it off with **Show OptiFine capes** on the Luka Online card |
| ClientTag server (clienttags.fluffykiwi.net, run by ooTruffle, the author of the ClientTag mod) | Only with the **Client Tags** card on (it is off by default), while you are on a multiplayer server: your Minecraft name, that you play on luka, and the UUIDs of the players in the player list, to show which client they use. The server checks with Mojang that the account is yours; your login token goes only to Mojang. It tells others who ask about you that you play on luka, for up to 90 seconds after you leave, and keeps your name, UUID, when you first and last signed in and which clients you used |
| Modrinth | Mods by other authors, and Argentum |
| Adoptium (its downloads are hosted on GitHub), or Amazon Corretto as a backup | Java |
| Minecraft servers | The ones you join, and the ones listed on the launcher's Servers page, which it pings to show player counts |
| Cloudflare and Google DNS (1.1.1.1, 8.8.8.8, cloudflare-dns.com, dns.google) | Only when your own DNS gives no answer for a server's address: luka asks them for that server's `_minecraft._tcp` record, nothing else |

Apart from Luka Online, OptiFine capes and the crash reports described below, these are the downloads and connections luka needs to work, so there is no switch to turn them off. Your Microsoft sign-in stays on your PC and is sent only to Microsoft and Mojang.

luka checks client.luka.wtf for updates every time you press Play. Without an internet connection it still starts for up to a day, with the list from its last check. The running game asks for the same list about every ten minutes, so an update can go in while you play. It sends nothing about you, and the **Live Updates** mod switches it off.

## Nvidia graphics cards

On an Nvidia card, the launcher sets Nvidia's "Vulkan/OpenGL present method" to Prefer native in a driver profile named `luka`, for luka's own copy of Java only. No other program is affected. To undo it, untick **Optimize Nvidia settings** on the launcher's Settings page and press Play once, which deletes that profile.

## Luka Online (api.luka.wtf)

Luka Online gives you a friends list and puts the purple luka icon beside the nametag of other players who use luka. It runs on luka's own service at api.luka.wtf, and it is on by default.

**What it sends, while you play with it on:**
- Your Minecraft name and UUID, when you start the game.
- The UUID of the Microsoft account chosen in the launcher, when the launcher opens and when you switch accounts, to find out whether it may use test versions of luka.
- That you are online, about once a minute.
- The address of the multiplayer server you are on, so your friends can see it and join you. Untick **Show friends my server** (or turn on **Streamer mode**) and it is not sent.
- Your luka version, Minecraft version and renderer (Vulkan or Normal), with that online signal. Only luka's team sees these, to know which versions are in use and who still needs to update; your friends don't. They are sent even when your server is not.
- The UUIDs of the players around you, to find out which of them use luka. The service only answers which of them are luka players.
- Your friend requests and your friends list.
- The messages you write to your friends.
- Which cape, wings and hat you wear, when you choose them in Cosmetics. The service keeps which cosmetics your account has (all of them are open to everyone; those of your rank, ones you bought and ones luka's team gave you are also noted) and which ones you wear.
- Which emote you play and since when, while you play one, so other luka players see it. Deleted within about a day.
- When you ping with Team Pings: the place, a short code made from the server address, and which teammates get it. Deleted after about 10 seconds, at the latest by a daily cleanup.
- Only when you join a team on the Team Base card (a test version for now): the team's name and members, a short code made
  from the server address, what is in the chests you open and where they stand, the building the team shares, which of its
  blocks stand, and who builds which layer. Only your team can read it. Chests are deleted 45 days after they were last
  opened, or at once with "Forget". Leaving the team as its last player deletes all of it. "Share what is in the chests I
  open" turns the chests off.
- With a team and "Share with my team" on the Partner Items card (a test version for now): the name of the partner item you
  used or were hit with, how long its effect lasts, and the name of the player you used it on, so your team sees the timer. Deleted when the effect is over, at the
  latest by a daily cleanup.
- With the Chat Games box on (a test version for now): when a server's chat game began, with the same short code of the
  server. Not the word, not who won, and nothing else from the chat.

**Messages:** only friends can write to each other. Messages are kept on api.luka.wtf for 30 days and then deleted; removing a friend deletes your conversation with them at once. They are not end-to-end encrypted: they travel over HTTPS, but the service stores them as text, so luka's team could read them. Do not send passwords or anything private. A player can send at most 20 messages a minute.

**Feedback form:** the game may ask you once, on the title screen, what you think of luka. Only if you fill it in and press **Send**, your text, the two FPS numbers you typed, your Minecraft name and UUID, the install id described below and the time are stored on api.luka.wtf, and you get a hat. Your name, FPS and text can be shown publicly, for example in a video about luka; the window says so before you send. **No thanks** stores only that this install and account were asked. Texts are deleted from the service after a year, or earlier if you ask luka's team on Discord; what was already published in a video stays there.

**How sign-in works:** your game asks Mojang for two things: its player certificate (the key Mojang gives every account for signed chat in newer Minecraft versions) and its own profile, which Mojang signs and which holds your name. It signs a one-time code from luka with that certificate and sends luka the certificate, the signature and the signed profile. luka checks Mojang's signatures with Mojang's published keys. Your Microsoft or Minecraft access token goes to Mojang only, never to luka, and the certificate's private key never leaves your PC.

**Who sees what:** other players can see that you use luka (the icon) and the luka cape, wings, hat and emote you show while you are online (in luka; you can hide other players' luka capes with **Show luka capes**). Only your friends see that you are online and, if you allow it, which server you are on. luka's team can see who has signed in, who is online, the server they share with friends, and which luka version, Minecraft version and renderer they run, to run the service.

**What it does not do:** no logs of your game chat, no recordings, no ads, and nothing is sold to anyone.

**Turning it off:** open the luka menu and switch off the **Luka Online** card. The client then stops sending friends and presence data to api.luka.wtf (it still sends the crash reports described below, which are not part of Luka Online). To have your account removed from the service, ask in the luka Discord.

## Store (Tebex)

Buying in the store is up to you; nothing is sent to Tebex before you press Buy. The checkout is Tebex's own page, and Tebex handles the payment under its own privacy policy. To open it, luka's service sends Tebex the item, your Minecraft name and UUID and your network address. luka never sees your card or payment details.

luka's service keeps, for each purchase, Tebex's transaction number, the item, your Minecraft UUID, the amount, and whether it was given, refunded or disputed, so that you keep what you bought.

To stop floods of requests, luka's service counts sign-in, crash and launch reports per network address. Only a scrambled form (a hash) of the address is kept, for about two hours.

## Crash reports (api.luka.wtf)

The launcher generates a random id once, when you first install luka, and keeps it in your install. It does not identify you and is not your Minecraft account. There is no switch for this; it is about luka's own stability, not about you.

**What it sends:**
- That random install id.
- When luka fails internally or the game crashes: which part failed, the error message, and the stack trace. Never anything you typed or any personal data.

**What it does not do:** known, harmless noise (a flaky network connection, an optional feature that is not installed) is filtered out before anything is sent.

## Sending logs (api.luka.wtf)

Only when you press **SEND LOGS** (on the launcher's Settings page, or at the bottom left of luka's title screen in the
game, or in the window the launcher shows after your game crashed) and then SEND, luka sends luka's team a zip of what they need to look into a problem. You choose what goes in;
each of these can be unticked:
- The game log of your last three sessions, with every line of game chat taken out. The log still contains your
  Minecraft name and the servers you joined.
- Crash reports and Java crash files from the last week, the FPS Profiler's results, replay render logs and the replay
  editor's last render job, the launcher's log, and your video and replay settings.
- Your operating system, Java version, processor and graphics card names, memory, and the mods you use.
- A debug session, if you recorded one. Only after you choose **Record a debug session first** in the launcher's SEND
  LOGS window and then play: while that one game runs, the launcher writes down once a second how busy your processor
  and graphics card are (in total and for the game), free memory, and on Nvidia cards the clock speed, power, temperature
  and slowdown reasons; once, your graphics cards and driver versions, screen resolution and refresh rate, and power
  plan; and when another program uses the graphics card heavily, that program's file name. The game writes down once a
  second its frame rate, frame times, memory and a few of its settings. It stays on your PC until you send it.

Always sent with it: your luka and Minecraft versions, renderer, the install id described above, and the note you
write (if any).

No account details, passwords or tokens are sent. The launcher also takes your PC's user name and computer name, e-mail
addresses and IP addresses out of what it sends. If the Discord app runs with the launcher (or you shared your Discord
account through Discord status), the report names your Discord account so the team can answer you. The zip goes through api.luka.wtf straight to a private channel of
luka's team on Discord, where it is read. A helper of the team also sends the parts that matter (your note, the
report details, error lines and the end of the logs, crash files, FPS Profiler and debug session results) to
Anthropic's Claude API, which writes a short summary for the team. api.luka.wtf
keeps only the report id, the install id, the size and the time, for 90 days. You get a report id to quote. At most
3 reports an hour from one install.

## Discord status (Discord app on your PC, api.luka.wtf)

While the luka launcher is open and the Discord app runs on your PC, your Discord profile shows that you use luka:
"Idle / In the launcher" with the time since you opened it, and while you play, luka's and Minecraft's version and
where you are (menus, singleplayer, or the server you joined), with buttons to luka's website and Discord. The game's
**Discord Status** module chooses what is shown (hide the server or the version, or no status while you play).
Streamer mode hides the server too.

To do this, the launcher talks to the Discord app on your PC, which tells it your Discord user. The launcher then
sends luka's team, at api.luka.wtf, your Discord user id, username and display name together with the Minecraft names
and UUIDs of the accounts saved in your launcher, and the install id described above. It sends this again only when
one of these changes. luka's team can look up which Discord user uses which Minecraft names. Nothing else about your
Discord account is read (no messages, servers or friends).

**Turning it off:** untick **DISCORD STATUS** on the launcher's Settings page. The status disappears and the launcher
stops sending your Discord name. To have what was already sent removed, ask luka's team on Discord.

## Copying a Lunar Client profile

Only when you click **Copy** in the luka menu's Profiles view, luka reads Lunar Client's settings files on your PC (the profile list and that profile's mod settings) and copies mod switches and HUD positions into a new luka profile. Nothing is sent anywhere, and Lunar Client's files are never changed.
