# luka changelog

The launcher shows the notes below on its News page, and https://client.luka.wtf/changelog/ shows all of them. Add a new `## version`
heading at the top for each release. A picture line right above a note belongs to that note.

## 6.1.1
**Fixed**
- 1.7.10 on Vulkan: blocks further away no longer look see-through or full of holes. New in 6.1.0. Start the game again to get the fix.

## 6.1.0
**New**
![Inspecting a sword, a bow and a golden apple](https://client.luka.wtf/changelog/6.1.0/inspect.jpg)
- Inspect: press Y to look at the item in your hand, with your own arms. Every kind of item has its own moves, and pressing the key again starts over smoothly.
![The new texture pack screen with a preview of the pack](https://client.luka.wtf/changelog/6.1.0/packs.jpg)
- New texture pack screen: each pack shows a scene with its blocks, sword, armour and its own font, before you pick it. Point at the icons and roll the mouse wheel to see more.
- Texture packs are applied two to three times as fast.
- Sort packs by newest first.
- Pack Maker has its own place on the left of the mods menu. The parts people change most are at the top, skies have a preview that goes through day and night, and every part has a button that puts it back.
- The mods menu opens where you left it when you close it with its key. You can switch that off in the settings.
- Wave, clap, cheer and five more emotes work while you walk.
- Ping right above a player's name tag.
- Freelook can be a toggle instead of a key you hold.
- Particles: a slider for each kind.
- Block Overlay: "No outline at all" hides Minecraft's own outline too.
- Motion Blur: blur on the 1.7 block hit, on from the start, and "Inspect only", which blurs just the inspect moves.
- Old Animations: packs that move the sword in your hand work now ("Pack's item position", 1.8.9).
- Launcher: "Old overlay support" for overlays made for OpenGL, on 1.8.9 with Vulkan. Off unless you switch it on.
**Replays**
- Replays and raw frame exports no longer freeze for a moment when a block is placed.
- Replays keep every movement your mouse reports, whatever your FPS.
**FPS**
- The game starts faster, about a fifth on 1.8.9 and 1.7.10. Part of it comes from a file the launcher makes in the background after you close the game once.
- The launcher signs you in while it checks the files, so pressing Play gets you into the game sooner.
- The mods menu opens faster.
- Many animated capes at once no longer make the game stutter.
**Fixed**
- The main menu sometimes took no clicks in fullscreen until you went to a window and back.
- Smooth button edges in every luka menu, and no more shadow around them.
- The crosshair keeps whole pixels at every size and GUI scale.
- Mouse Movement and the cm/360 setting use the same DPI.
- When WebView2 is broken, the launcher says so and can repair it. Before, it closed without a word.
**Linux**
- On Wayland desktops with scaling (125%, 150% and so on) the picture is sharp now. Before, it was drawn smaller and blown up.
- Fullscreen on Wayland always uses your screen's full resolution.
- Copy and paste between the game and other programs works on Wayland.

## 6.0.2
**Fixed**
- Scroll bars can be clicked and dragged everywhere now: cosmetics, sounds, video settings, schematics, the Pack Maker, drop-down lists and more. Clicking above or below the handle jumps there, also in Minecraft's own lists like Controls and Language.

## 6.0.1
**Fixed**
- The edges of the buttons in the Esc menu and other luka menus no longer flicker.

## 6.0.0
**New**
- New look: the title screen, the Esc menu, the mod menu, the replay screens and every other luka menu got a cleaner design. Everything is still where it was, and windows take up less of your screen. Multiplayer is now the highlighted button on the title screen.
![HUD presets with a list of saved looks and a preview](https://client.luka.wtf/changelog/6.0.0/hud-presets.jpg)
- HUD presets: save how your whole HUD looks, switch between looks and share them with a code.
![The search with Minecraft settings and mod settings in one list](https://client.luka.wtf/changelog/6.0.0/search.jpg)
- Search finds every setting: Minecraft's own, the ones in mods and the client's. Change it right there, or click its name to go to its page, where it lights up for a moment.
- Chat and titles can be moved and resized in the HUD editor.
- Name tags: pick the background colour and how see-through it is, or let it follow the team colour.
- Ambiance: one mod for the time of day, the weather, the sky colour and the fog, only on your screen. It takes the place of Time Changer, Custom Weather and Fog Control. What you had on stays on.
- Live updates: after this version, new luka versions go into your running game on 1.8.9 and 1.7.10. It waits for a quiet moment, never in a fight, and the chat tells you. Some updates still need a restart. You can switch it off with the Live Updates mod.
- Texture packs change while you keep playing, without the loading screen. Very large packs and packs a server sends still load the old way.
- Camera: third-person distance from 1 to 12 blocks.
- Colour Correction: five new looks, Cinematic, Sunset, Pastel, Faded and Night.
**Replays**
- Camera points are easier: numbered cameras stand in the world with a line between them, and the timeline shows each one.
- Rendering is a lot faster. On Vulkan a clip with heavy motion blur renders about six times as fast as before.
- Render at any frame rate from 1 to 1,000,000 FPS.
- When you export a video, Discord can only be picked up to 60 FPS.
- Long recordings open faster, and the timeline is there at once for new ones.
- The replays folder is tidy: one file for each replay, and videos go to "Videos".
- Launcher 4.1.0 has a new, faster replay editor.
**FPS**
- Full lobbies run a lot better on Vulkan. With 80 players on an RTX 3070: 3,370 to 4,990 FPS on 1.8.9 and 2,910 to 4,050 FPS on 1.7.10.
- Motion Blur and Colour Correction cost a lot less FPS on Vulkan. With both on, on an RTX 3070: 3,840 to 5,960 FPS on 1.8.9 and 4,310 to 7,040 FPS on 1.7.10.
- Hitboxes, name tags, floating text and rain cost less FPS.
- On Vulkan every frame the FPS counter counts now reaches your screen. Before, most of them were skipped at very high FPS, so in an empty place the number can be lower than it was while you really see many more frames.
**Fixed**
- The game could freeze for good or crash while closing on some graphics cards.
- The game could close by itself on Vulkan when a menu was open while signs loaded.
- Texture packs could bring the FPS down to almost nothing on Snapdragon laptops.
- The team view of servers that use it works again.
- No hit delay from a server always ends when you leave that server (1.8.9).
- Animated skies in some packs flickered or showed thin lines at the edges.
- Some text had coloured edges behind it.
- Eating made its sound twice, and holding food could make noise on some servers.

## 5.1.1
- Team HUD is gone: the list, the marks on the XP bar and the marks through walls. It showed how far away players are, and that gave away invisible ones.
- The Combat 1.7 Feel card is gone (1.8.9). In the game only the server can switch these things on or off. Your own choice is in the launcher: Settings > Game > No hit delay, which now also covers "Disable block miss penalty". Using an item while digging works only where the server allows it.
- Clear water and Clear lava (Overlay Tweaks) now hide the top of water and lava, so you can look into it. The fog stays. What they did before is now called "No fog underwater" and "No fog in lava", and your old choice moves there.
- The luka logo also shows on servers that put players' names on armor stands (1.8.9), and it has the right colour for every rank.
- Friends list: the buttons no longer cover names and ranks. Click a friend to chat.
- Smooth block-hits are off until you turn them on in Motion Blur.
- Keystrokes: "Background" is now the background of the keys. The box behind all of them is a switch of its own and off by default.
- HUD boxes: new options for border width, number colour, text position and smallest width.
- Cheater Alerts (1.8.9): five new checks (No fall, Step, Phase, Water walk and Impossible view), the number of signs in each alert and a list of suspicious players. It can still be wrong, so treat it as a hint.
- Fixed: Cheater Alerts warned about kill aura when someone ate or blocked while hitting. "Keep sprint" is off by default now, because players on newer Minecraft versions looked like cheaters.
- Fixed: with some texture packs the letters of the Minecraft font stood too far apart.
- Fixed: smooth text sat slightly too far right in its box.

## 5.1.0
![The Settings page with its tabs at the top and dropdown lists](https://client.luka.wtf/changelog/5.1.0/settings.jpg)
- Settings page: more fits on it. The tabs sit beside the title and the side column is gone. "Style" is now called "HUD look" and "Appearance" is now "Menus". Settings with more than three choices open as a list instead of arrows.
![The mod list with the new star on every card](https://client.luka.wtf/changelog/5.1.0/mods.jpg)
- Mod cards: a slimmer star at the right that is always there, and no gear. Click a card to open its settings. The search text no longer runs into the star, and the search also finds mods that live on the Settings page, like Centred inventory.
- HUD editor: the corner dots shrink with small items and no longer cover them. With items side by side you can grab the one next to the selected one.
- Cheater Alerts (1.8.9) has five new checks: Bunny hop, Safewalk, Bed breaker, Auto potion and Fake lag. Fake lag is off until you turn it on, because a bad connection can look the same. Autoblock, Less knockback, Scaffold and Bridge assist notice more signs. It can still be wrong, so treat it as a hint. Thanks to Vigil by HungerNet, an open source mod these are based on.
- The before and after picture on a mod's page stays where you slide it, also all the way to one side, and has round corners.
- Fixed: in Cosmetics the tabs and All, Animated and Still did not react while you were scrolled down.
- Fixed: with the Minecraft font, text in the boxes of the menu sat too low.
- Fixed: the luka logo on name tags hung out below the name's box. It is inside the box now.

## 5.0.2
- Fixed: with some texture packs, swords and other held or dropped items looked flat on 1.8.9.
- Fixed: on some keyboard layouts the number keys did nothing in the inventory, mostly on Linux. Drop and the other inventory keys had the same problem.
- Replays: Keystrokes now shows every key. Extra keys and keys from a custom layout stayed dark before, and quick right clicks ran together.

## 5.0.1
- Motion blur: the trail is as long as it was before 5.0 again. 5.0 made it longer on most monitors, and that looked like ghosting. "Trail tuned for (fps)" and "Blend every Nth frame" are back as well.
- Motion blur: turn on "Separate hand blur" and your hand gets its own strength, from 0 to 10. With a shader pack, hand and world share one strength.
- Block-hits are smooth now: your sword glides into the block and back instead of jumping there. It works with Old Animations too. Turn it off with "Smooth block-hits" in Motion Blur.
- Replays: your own hand is always smooth, whatever you hold and also when you swap items. This includes videos you render.
- Fixed: with "Hand only" motion blur, the item in your hand could disappear while a menu was open.

## 5.0.0
![The new mod menu with a star on every mod, a sorting row and the favourites on top](https://client.luka.wtf/changelog/5.0.0/mod-menu.jpg)
- New mod menu: every mod has a star. Click it and the mod moves to the top of the list. There is a new row to sort and filter, and every mod has a new page with a preview and its settings in clear groups.
- Import from other clients: bring your mods, their settings and your HUD layout over from Lunar, Badlion, Feather, NoRisk or OneClient. New players are asked on the first start. If you already play on luka, find it in Profiles.
![The page of Cheater Alerts with a switch for every check](https://client.luka.wtf/changelog/5.0.0/cheater-alerts.jpg)
- Cheater Alerts, a new mod for 1.8.9: it watches the players around you and tells you in chat when someone looks like a cheater, for example with kill aura, reach or auto block. It can be wrong, so treat it as a hint. Only you see it.
- Client Tags, a new mod for 1.8.9: shows which client other players use, next to their name and in the player list. It is off until you turn it on. Thanks to ooTruffle, who made the original and runs the server.
- Replays now show what you saw: server waypoints, your own waypoints, Team View and the faction or team tags the server puts over players' heads. They follow the timeline when you jump forward or back. Older recordings show the server's ones too.
- Replays: your hand holds the right item again after a jump on the timeline, and the replay menu fills the window at every Menu size.
- CPS: the line between left and right clicks is a real line now, and you can turn it off so only the two numbers show.
- Chroma: new styles for moving colours on HUD boxes.
- Motion blur: the length of the trail follows your FPS by itself now, so a level looks the same on every PC.
- Item stitching: the tiny see-through dots along the edges of held and dropped items are gone. Turn it off in Options > Video Settings > Quality.
- Sensitivity can be set to every percent, FOV goes up to 150, and FOV Changer has a slider for how much sprinting changes it.
- Name tags no longer cut a hole into glass and ice behind them.
- Name tags and signs far away show letters again instead of small bars.
- Linux: you can type or paste the folder for your videos.

## 4.6.1
- Fixed: with the Vulkan renderer, FPS could get stuck at exactly double your monitor's refresh rate, for example 800 on a 400 Hz monitor or 720 on a 360 Hz one. The game no longer waits for the screen there, so it can run as fast as your PC allows.

## 4.6.0
![The FPS boost switch at the top of the Performance page](https://client.luka.wtf/changelog/4.6.0/fps-boost.jpg)
- FPS boost: one switch for more FPS, in Options > Video Settings > Performance. Choose Low, Medium or High, and Off gives you your old settings back. With 60 players in view our test PC went from 3,120 FPS to 4,190 on Medium and 4,710 on High (1.8.9, Vulkan, RTX 3070, 1080p).
- Entity distance: a new slider on the same page that sets how far away players, mobs and items are drawn.
- Low latency costs much less FPS now. With a shader pack and 200% render scale our test PC runs at 280 FPS with it on and 283 with it off; before it was 183. The delay is still shorter than with it off, but not as short as before. This is for Vulkan.
- Mouse Sensitivity, a new mod: type your mouse's DPI and the cm/360 you want, and Minecraft's sensitivity is set to match.
- Your chat and your menu stay open when you are sent to another lobby. What you were typing stays too. Chests still close. You can turn it off in Mods > Screen Tweaks.
![Minecraft's own title screen with luka's mark in the corner](https://client.luka.wtf/changelog/4.6.0/home-screen.jpg)
- Home screen: you can have Minecraft's own title screen, with a small luka mark in the corner that opens your mods, accounts and skins. Choose it in Settings > Appearance > Title screen.
- TPS, a new HUD box: how fast the server is running. 20 is full speed.
- Clock is back as a HUD box, in 24 or 12 hours, with or without seconds.

## 4.5.0
![Four skies made with the new sky maker: night clouds, a bright day, a sunset and northern lights](https://client.luka.wtf/changelog/4.5.0/own-skies.jpg)
- Your own sky: Sky Shader is a mod of its own now, in Mods > Sky Shader, and you can build your own sky in it. Choose "Make my own" and set the colours, clouds, northern lights, milky way and the glow at the horizon, or press "Surprise me" for a random one.
- Your own picture as the sky: choose "My picture", press "Open folder" and put a drawing, a photo or a panorama in (PNG or JPG). Save the picture again while you play and the sky changes with it.
- Share a sky you made: "Copy this sky as a code" and send the code to a friend. They copy it and press Paste in the same place.
- Sky Shader works on both renderers now, and with resource packs that have their own sky: replace the pack's sky, mix the two, or keep the pack's. It can take its colours from the pack too. Your old sky settings move over.
![Swords, blocks and other items lying flat on the grass](https://client.luka.wtf/changelog/4.5.0/item-physics.jpg)
- Item Physics, a new mod: dropped items tumble while they fall and lie flat on the ground.
- Input Latency Monitor, a new HUD box: an estimate of the time from your click to the picture that shows it.
- OptiFine capes: you see the capes of players who have one. Turn it off in Settings > General > Luka Online.
- HitFix (1.7.10): the red flash and the hurt movement of players you hit look the same as without HitFix again.

## 4.4.2
![The Profiles page with a profile that was just added from a code](https://client.luka.wtf/changelog/4.4.2/profile-codes.jpg)
- Profiles: share your setup with a code. Open Profiles and press Share, then send the code to a friend, for example in Discord. They copy your message, open Profiles and press Paste code. It is added as a new profile, so their own setup stays.
- A code holds your mods, their settings and your HUD layout. Chat macros, your Nick Hider name, your own messages and your keys are not in it.
- Your Default profile can be shared too.

## 4.4.1
![The new account screen with a list of accounts and a scroll bar](https://client.luka.wtf/changelog/4.4.1/accounts.jpg)
- Alt Manager: a new look that matches the rest of luka, and it opens inside the game now instead of in a separate window. Long lists scroll with the mouse wheel or the bar at the side. Hover over an account to remove it.
- Resource packs: both lists have a scroll bar you can drag.
- Pack Maker: an item can take the look of another item. Give your stone sword the look of a diamond sword, for example. Choose the item on the left and click "Another item's look".

## 4.4.0
![Capes, wings and hats in the Cosmetics screen, all of them free](https://client.luka.wtf/changelog/4.4.0/free-cosmetics.jpg)
- Free cosmetics: every cape, every pair of wings, every hat and every emote is now free for everyone. Pick them in Mods > Cosmetics and Mods > Emotes. You need to be signed in with a Microsoft account and have Luka Online on.
- Emotes: press B to open the wheel. You can change the key or turn it off in Mods > Emotes.
- Resource packs with big animated pictures no longer take the game down to a few FPS. One of them ran at 2 FPS with a menu open on our test PC and now holds 200, which is where we capped the test. They also need far less memory.
- Animated hotbars from a resource pack now move while you play, not only in menus.
- The Esc menu is Minecraft's own again, with a Mods button. If you liked luka's, switch it back in Settings > Appearance > Pause menu.
- Main menu: Singleplayer is on top again and Multiplayer below it.
- Alt Manager: the account list scrolls.
- Enchantment Glint, a new mod that replaces No Glint and 1.7 Glint: choose the 1.8 or 1.7 look, your own colour, strength and speed, or turn the glint off.
- Pack Maker: an animated sword no longer flickers after you paint it. Painting now goes on every frame, and "Copy this frame to all" repairs a sword you painted before.
![Three of the new skies side by side: nebula, aurora and galaxy](https://client.luka.wtf/changelog/4.4.0/shader-sky.jpg)
- Shader sky: a moving nebula, aurora or galaxy instead of the normal sky, with stars that twinkle. You pick the colour, speed and size, and whether it only shows at night. It needs Vulkan and is off until you turn it on in Video Settings > Quality. It costs little: with half the screen sky, 7,550 instead of 8,600 FPS on our test PC (RTX 3070, 1080p).
- Motion blur costs about a third of what it did on Vulkan and looks the same. With it on, our test PC went from 3,960 to 6,380 FPS on 1.8.9 and from 4,080 to 6,770 on 1.7.10.
- Schematics (1.8.9): left click works again after you have placed blocks.
- 1.7.10: resource packs can colour placed lily pads.
- Animated textures that leave out some of their pictures now move instead of standing still. On 1.8.9 this needs Vulkan.
- 1.8.9 with a shader pack: signs and banners no longer vanish when you switch the pack on, waypoints and the Schematics preview now show, and TNT countdowns are readable.
- Vulkan on 1.8.9: stained glass has the right colour with resource packs that join glass, like Faith. All colours looked black or grey before.
- Vulkan: fixed two faults that could close the game when a shader pack was changed or switched off.

## 4.3.1
- Vulkan: a second crash on Snapdragon laptops, seen on the title screen with resource packs whose connected textures move. Other graphics cards draw as before.
- Crash reports of the Vulkan renderer say more about what the graphics driver was doing.

## 4.3.0
![The same blocks with luka's borders in blue and in grey, with the resource pack's own, and with none](https://client.luka.wtf/changelog/4.3.0/block-borders.jpg)
- Block Borders: your own border around glass, wool, clay, planks, end stone, obsidian and more, instead of the resource pack's. Colour, thickness and blocks can be chosen, and blocks of the same kind join into one shape. Thickness 0 takes the borders off. It is off until you turn it on in Mods > Block Borders.
- 1.8.9 with Vulkan: far terrain is drawn with fewer, larger faces and looks the same. On our test PC (RTX 3070, 1080p): 10% more FPS at 12 chunks, 29% more at 32 chunks.
- Vulkan: more FPS with resource packs that have their own sky, most of all when you look at the ground or at buildings.
- 1.7.10: a lot more FPS with swords and other held items when your resource pack has HD items. With 12 armed players close by it went from 1,825 to 4,210 FPS on our test PC (Vulkan, RTX 3070).
- 1.7.10 with Vulkan: more FPS when players with enchanted gear are in view.
- Vulkan: the ground is drawn faster, and frames wait less for each other.
- HUD, name tags, signs and particles take less work.
- Vulkan: up to 11% more FPS with many players in view when other programs use the graphics card too.
- A waypoint you stand right above or below no longer colours the whole screen, and no longer costs FPS.
- Fancy graphics: the dark screen edges cost nothing any more while they cannot be seen.
- The crash screen: when luka catches a crash you can go straight back to your server, and its text is always readable.
- Vulkan: a crash while loading big resource packs with connected textures, seen on a Snapdragon laptop.
- 1.8.9 with Vulkan: chests, signs and heads were slower from 24 to 26 December.

## 4.2.1
- Keys: one key can now do several things at once. Before, when a luka key and a Minecraft key were the same, only one of them worked.
- Pings, hold keys and other luka keys work on every key now, also on ones that did nothing before.
- Hold to show: with a key set, the box shows only while you hold it.

## 4.2.0
![The next block to place in green, the ones after it numbered](https://client.luka.wtf/changelog/4.2.0/build-guide.jpg)
- Schematics (1.8.9): a build guide. It works out the best order for the whole building and shows the next blocks, the current one in green, with an arrow when it is far away. Turn it on in Mods > Schematics with "Show me what to place next, and where to stand".
- Filler blocks: when you have to climb, the guide tells you where to put a filler block, and at the end which ones to break again. You pick the block. luka never places or breaks anything for you.
- Stairs, doors, chests, slabs and logs come out right: the guide picks a spot where they do and tells you which way to look or where to click. Water and lava wait until the walls around them stand.
![The XP bar with two teammates as faces and the others as dots](https://client.luka.wtf/changelog/4.2.0/xp-bar.jpg)
- Teammates on the XP bar: a dot shows which way each of them is, like in new Minecraft versions, with a small arrow when they are above or below you. Dots or faces, the colours and off: Mods > Team HUD > XP bar.
- Team Pings: they now reach a teammate who started luka after you, and teammates who joined the same server under another address. Both of you need 4.2.0 for that.
- Keys: when two mods use the same key, the mod menu says which ones.
- Mod menu: mods that are off now show what their box looks like instead of an empty one (Session, Bed Wars HUD and Stats, Item counter). Things like "Reset now" are buttons, and the Sounds page has the new look.
- Holograms: text above NPCs and crates stands where the server put it, no longer inside them.

## 4.1.1
![The Esc menu twice: luka's column in the middle, and the buttons where Minecraft puts them](https://client.luka.wtf/changelog/4.1.1/esc-menu.jpg)
- Esc menu: the buttons are no longer thin and flat on the Normal GUI scale. If you want them back where Minecraft puts them, set "Pause menu buttons" to Minecraft in Settings > Appearance.
- Menu size: with Minecraft's font, the version, account and skin in the corners of the title screen now grow and shrink together with the buttons. At big sizes the left side of the mod menu fits again.
- Tip: want Right Shift to open the mods straight away? Set "Menu key opens" to Mod list in Settings > Appearance.

## 4.1.0
![Markers from teammates in the world, each with a name and distance, one red for danger](https://client.luka.wtf/changelog/4.1.0/team-pings.jpg)
- Team Pings: press G to mark the place you look at. Teammates who also use luka see it on their screen, through walls, with your name and how far it is. Press twice quickly for a red danger marker. It is gone after 8 seconds, and four quick pings in a row need a short break. Only your own team gets it. Key, size, time and sound: Mods > Team Pings.
![Build Height with "Set the limit myself" on and the limit typed in](https://client.luka.wtf/changelog/4.1.0/build-height.jpg)
- Build Height: set the limit yourself. Turn on "Set the limit myself" in Mods > Build Height and pick or type any height from 1 to 256. It then counts on every server and in singleplayer. On 1.7.10 the number of blocks left is now right too, it was too low before.
- Pack Maker: a look you pick is in your game right away, without the long reload. The "Use my mix" button is gone. The My mix switch turns all your picks on and off.
- Many texture packs: the game no longer freezes for seconds when you add a new pack while playing and turn it on.
- Hurt camera: "HurtCam tilt: Away from the hit" now works. The screen leans away from the side you were hit from. To use it, turn off "Use OLD HurtCam type" in Mods > Camera.

## 4.0.8
- Name tags: invisible players no longer show a name tag on servers that send their own tags. Teammates still see each other's.
- Vulkan: the game keeps running when the graphics driver crashes while it builds a shader. That could close the game right when you joined a world, mostly on new NVIDIA drivers.
- Laptops with a Snapdragon chip (1.8.9, Normal renderer): plainer drawing on these graphics drivers, against a crash when entering a world.

## 4.0.7
![Holding planks: the places for planks stay visible with green frames on the ones you can place now, the rest of the house is faded](https://client.luka.wtf/changelog/4.0.7/held-block.jpg)
- Schematics (1.8.9): shows where the block in your hand goes. Hold a block of the building and its places stay visible while everything else fades. Green frames mark the ones you can place right now, and the nearest one also shows through walls. You can switch it off in the Schematics screen under "Show the building".

## 4.0.6
![A house from a saved building: the lower half is built, the rest is see-through, one wrong block is red](https://client.luka.wtf/changelog/4.0.6/schematics.jpg)
- Schematics (1.8.9): shows a saved building as see-through blocks in the world, so you can build it by hand. Put .schematic files in the schematics folder, then open Mods > Schematics to load, move, turn or mirror one, look at it layer by layer and see which blocks you still need. Wrong blocks turn red, wrongly turned ones orange. Click two corners to save a building of your own. It never places blocks for you.
- Don't want it? Switch Schematics off in the launcher's Settings and the mod is not installed at all.

## 4.0.5
![Video Settings with the GUI scale set to 6x](https://client.luka.wtf/changelog/4.0.5/guiscale.jpg)
- More GUI scales: Options > Video Settings > GUI scale now has every size your window has room for, not only Small, Normal and Large. That is up to 4x at 1080p, 6x at 1440p and 9x at 4K. Right click goes back one step, there and on the other choices in Video Settings.
- DamageTint: "Leave enchant glint untinted" now also works on 1.8.9 with the Normal renderer.

## 4.0.3
![A player being hit, left with the enchantment shine over the hit colour, right without it](https://client.luka.wtf/changelog/4.0.3/hitglint.jpg)
- Hit colour on enchanted armor: the enchantment shine is now gone while the hit colour shows, so the whole armor has one clear colour. On 1.8.9 this works with "Tint armour too" and is on by default. On 1.7.10 it is off by default. Find it in Mods > DamageTint > "Hide armour glint on hit".

## 4.0.2
![A number typed into the box beside a slider](https://client.luka.wtf/changelog/4.0.2/values.jpg)
- Type any value: every slider in the mod menu has a number box. Click or double click it, type, press Enter. Exact numbers like 0.33 stay as you typed them, dragging still goes in steps. Up and Down change the number, Tab goes to the next one, Esc cancels. The volumes in Sounds have the box too.

## 4.0.1
![The size sliders in Screen Tweaks above a smaller hotbar](https://client.luka.wtf/changelog/4.0.1/sizes.jpg)
- Hotbar and inventory size: both are sliders now, from 0.1 to 3, instead of a few fixed steps. 1 is the normal size, 0.5 is half. Text, numbers and shadows stay clean at every size. Your old setting carries over. Find it in Mods > Screen Tweaks > Sizes.
![The feedback form with two FPS numbers and the Top Hat](https://client.luka.wtf/changelog/4.0.1/feedback.jpg)
- Tell us what you think: the title screen asks once for your FPS before and with luka and a few words, for a video about luka. Your name is shared with it, and you get the Top Hat for free. Say no and it never comes back.
- 1.7.10: hearts, hunger and the hotbar no longer turn dark when you look at yourself (F5) on servers that give you their own name tag.
- A small hotbar no longer sits a little below the edge of the screen at some window sizes.

## 4.0.0
**Highlights**
![Pack Maker with sword looks from many packs](https://client.luka.wtf/changelog/4.0.0/pack-maker.jpg)
- Pack Maker: build your own texture pack from the packs you have. The sword from one, the hearts from another, wool from a third. The same look in several packs shows only once.
![The texture painter with a sword in new colours](https://client.luka.wtf/changelog/4.0.0/painter.jpg)
- Draw your own textures: open any texture in the game, paint it pixel by pixel or give all of it a new colour, and see it in your hand right away.
![luka players with hats and animated capes](https://client.luka.wtf/changelog/4.0.0/cosmetics.jpg)
- Hats and moving capes: cosmetics can now be hats and long animated capes. Capes can also flow like cloth (Mods > Luka Online > Cape movement).
![Average FPS with 40 armed players, before and now](https://client.luka.wtf/changelog/4.0.0/fps.jpg)
- More FPS in big fights: with 40 armed players around, 1.7.10 has almost 8 times the FPS on Vulkan and almost 3 times on Normal. 1.8.9 has about 15 % more.
![The first page of the new launcher](https://client.luka.wtf/changelog/4.0.0/launcher.jpg)
- New launcher: your character, your servers on the first page (one click starts the game and joins), all your replays, and a news page with pictures.
![The video editor in the launcher](https://client.luka.wtf/changelog/4.0.0/editor.jpg)
- Video editor in the launcher: cut, crossfade, speed, text, music and effects on a timeline, and hits that land on the beat of the song. Open it from Replays.
![The replay studio with a clip on the timeline](https://client.luka.wtf/changelog/4.0.0/replay-studio.jpg)
- Replay studio: change names, skins, time of day and weather for each clip, hide players, and zoom or aim the camera.
![A firework where a player was killed](https://client.luka.wtf/changelog/4.0.0/kill-effects.jpg)
- Kill Effects: fireworks, lightning, flames and more, with a sound, where a player you killed stood. Replays show them too.
![A speed bridge counted by Techniques](https://client.luka.wtf/changelog/4.0.0/techniques.jpg)
- Techniques: counts your speed bridges, towers, block-ins, block clutches, tellies and combos, keeps your bests and can save a clip.
![The Right Shift screen on top of the game](https://client.luka.wtf/changelog/4.0.0/hud-editor.jpg)
- Right Shift: move your HUD right where you see it. Mods, Cosmetics and Settings are one click away.
![The new title screen](https://client.luka.wtf/changelog/4.0.0/title-screen.jpg)
- New menus: title screen with backgrounds to choose from, pause menu, server list, options, resource packs and replays. The old look: Settings > Appearance > Game menus.

**New**
- Crosshair: draw your own on a grid, starting from any shape.
- Sounds: turn single sounds down or off, like the ding on a kill.
- Now Playing: previous, play and next in the chat, a panel with the cover and a bar to jump in the song, and keys. It can be removed in the launcher, like replays.
- Build Guides: chunk borders, and light levels where mobs can spawn.
- New HUD boxes: Session (time, kills, deaths, K/D, streak), Inventory, Paper Doll, Speed and Stopwatch.
- Bring settings over: the launcher copies controls, servers and resource packs from Minecraft, Lunar, Badlion, Feather, OneClient, AxolotlClient, Prism, CurseForge and Modrinth.
- Server list and replays show as a grid with pictures.
- Replays become video without a game window. Render scale 1x to 4x for smoother edges.
- A message from a friend shows as a small pop-up, with a limit so nobody can spam you.
- Profiles can follow the server you join.
- Expert mode (Settings > Appearance): see what differs from the defaults, what each HUD part costs, and type exact values.
- Linux: recordings with microphone and desktop sound, and faster video export on AMD and Intel cards.

**More FPS**
- Vulkan: about 8 to 15 % more FPS at larger render distances.
- Normal (1.8.9): about 13 % more FPS with many players around.
- Particles: over 30 % more FPS on Vulkan and over 20 % on Normal in scenes with thousands of them (1.8.9).
- Fewer short stutters in fights and while flying over new land. Animated capes run without stutters.
- Waypoints cost far less when you have many of them.

**Fixed**
- Singleplayer (1.8.9): closing the game inside a world no longer loses what you built since the last autosave, and leaving a world can no longer freeze the game.
- A damaged settings file no longer stops the game from starting: it is set aside and that part starts with its defaults.
- 1.7.10: joining a very fast server no longer ends in a lost connection.
- Team View and Team HUD: the marker of a team mate no longer disappears when they come close.
- Capes and wings of some players no longer stay invisible in long sessions.
- Luka Online follows when you switch accounts, and Nick Hider shows at once on Vulkan.
- Stretched resolutions work on Normal too, in a window, fullscreen and borderless.
- 1.7.10: no more big blue blocks in front of you with a potion effect. Connected textures also on glass panes, iron bars, ladders, rails and vines (Vulkan).
- Shader packs: the hotbar and hearts no longer turn dark when a name tag is on the screen.
- Replays show your zoom, find more kills, keep their cuts when you rename them, and videos no longer start with far blocks missing. 1.7.10 has the camera path and upright 9:16 videos.
- The HUD no longer turns grey with luka's own font.
- Resource packs: random mob skins show on 1.8.9 Normal, and skies without fade times show.
- Long names stay on the player list.
- The launcher no longer switches you to Normal after a crash that had nothing to do with Vulkan.
- Linux with a very old Intel chip (4th generation and older): luka uses the Normal renderer instead of drawing green blocks.
- Many fixes to recordings, settings, joining servers and the Vulkan renderer.

## 3.4.2
**Fixed**
- Replays: a shop window closed right after a purchase no longer stays on the screen for the rest of the replay.
- Replay studio: the picture cache (.studio-thumbs) no longer fills up: pictures are about ten times smaller, no sound copy is kept, and old pictures are cleaned up.

## 3.4.1
**New**
- Replays: Render scale in All settings (1x to 4x) draws each video frame bigger and shrinks it for smoother edges (anti-aliasing).

**Fixed**
- Players no longer go missing in replays after rewinding or skipping, for example across a new round.

## 3.4.0
**New**
- Wings can be bought in the Store tab of the Cosmetics menu and worn, like capes.
- Screen Tweaks can hide the hunger bar and the armor bar.
- Replays: Save clip (C) writes the In-Out part as its own replay file and puts it on the studio timeline.
- DamageTint: with Tint armour too, the enchantment shine on armor keeps its own colour (can be switched off).

**Fixed**
- The luka logo now shows next to nametags that servers replace with their own (faction and team tags in game), not just plain names.
- Coordinates on the right side of the screen sit against the edge and grow to the left.
- Armor from custom item packs (such as enchantment overlays) changes with the armor you wear instead of keeping the first look it showed (Vulkan).

## 3.3.3
**New**
- Containers (off until you turn it on): in Bed Wars shop menus a left or right click buys the item without it jumping onto your cursor, on any server.
- Replays show your F5 view, where you looked with Freelook, and your chat as you saw it: the open chat box with what you typed, and messages only your client showed.
- Hotbar keys bound to mouse side buttons now move items into that slot in inventories and chests, like number keys.

**Changed**
- Middle click in menus works even when Pick Block is bound to another key.
- In a replay, F5 switches between the recorded view and first person, behind and front.

**Fixed**
- Chat lines no longer pile up again each time you skip around in a replay.

## 3.3.2
**Changed**
- Wings sit flat against your back, start between the shoulder blades and rise up and out in a V instead of hanging low and floating behind you. They also lean with your body when you sneak.

## 3.3.1
**New**
- Keystrokes: a "Custom" layout. Press Edit keys on the card to place your own keys: drag to move, drag a corner to resize, snapping to other keys. Pick any key or game action for each one, write your own label, add a space bar or mouse keys with CPS.
- Wings you own can now be worn from the Cosmetics menu.

**Changed**
- Cape and wings changes now show for other players within about 30 seconds instead of up to 5 minutes.
- Wings move smoothly between standing, running, gliding and sneaking instead of snapping, and no longer replay the landing on every step or slab.

**Fixed**
- Footsteps from players far away or behind walls sounded right next to you, most of all on wood (1.8.9).
- Replays: your own sneaking was not shown.
- Replays: the sword sometimes dipped lower than it should while swinging.
- Replays: flying the free camera made a player standing still play footsteps.

## 3.3.0
**New**
- New Cosmetics menu: your capes first, then the rest, with search, All / Animated / Still and a preview of your player that you can turn.
- Wings: see them on other players and try them on in the Cosmetics preview. Wearing them is coming soon.
- Jump Reset (HUD, off by default): after a hit it shows how your jump lined up: Perfect, ticks late, ticks early or No jump, with how often you get Perfect.
- Hitboxes: "In-range colours" change a player's box colour while they are in reach.
- Replays (1.8.9): camera path keyframes. In the replay viewer N adds a keyframe from the free camera, M removes the nearest one (Shift+M removes all) and P follows the path. Videos follow the path when a replay has 2 or more keyframes.
- Replays (1.8.9): a 9:16 video size for TikTok, Shorts and Reels, with the HUD kept clear of the app's buttons and captions.

**Changed**
- Capes look sharper and smoother, most of all HD capes and capes further away. Still capes keep their full resolution.
- Desktop sound and microphone for replays are now set on the Instant Replay card (Sound).

**Fixed**
- The Reach display showed the wrong distance in combos.
- Players were sometimes not drawn (Normal renderer, 1.8.9).
- Vulkan: particles past your render distance were not drawn (for example at render distance 2).

## 3.2.0
**New**
- Change skin: a new button under your account on the title screen. Use a player's name, a link to a PNG or a picture from your PC; slim or classic arms are worked out from the skin, and skins you used are kept for next time.
- Replays can record your desktop sound and your microphone as their own tracks (Windows; Replays > Settings, pick the microphone there). Turn the game, desktop and mic up, down or off in the replay's Esc menu before making a video, and in Luka Studio. Each track can also be deleted.
- Hitboxes: "Show boxes on" picks what gets boxes (everything, players only, or kinds you choose such as mobs, dropped items and arrows), and "Vanilla boxes" draws the game's own boxes.
- Move the mods menu: drag an empty part of it to see your changes while it is open; double-click an empty part to centre it again.
- Coordinates: "Numbers only", and the X, Y and Z switches let you keep just one (for example only Y). Build Height: "Number only".
- Resource packs: a Random pack button.

**Changed**
- Crouching now moves the camera to your real eye height, where your hits and block picks start (1.8.9). Old Animations' Sneak depth now only lowers the player models.

**Fixed**
- Turning off block break particles also hid the dust from sprinting and landing.
- The CPS counter (and the Keystrokes CPS) showed 17 to 30+ after jumping around in a replay or starting a video from the middle of a clip.
- Luka Studio videos could draw the HUD about 3 times too big.
- An overlay pack's items could lose to custom item textures from the pack under it.
- 1.7.10: text could turn magenta after switching to a pack with an HD font and back.
- 1.7.10: custom item textures from packs (mcpatcher/cit) did not load.

## 3.1.3
**Fixed**
- The mouse pointer was missing in the replay viewer, and sometimes in the game after leaving a replay.
- The Replay menu and the tour were drawn too small after making a video, and clicks landed beside the buttons.
- Videos made in the background could show the pause menu over every frame (for example after a Bed Wars game started).
- Luka Studio on Vulkan: the timeline pictures and preview showed garbage, and thin lines cut across the studio.

## 3.1.2
**Performance**
- Higher FPS at very high frame rates: when frames come faster than 1 ms apart, luka still draws every frame but shows at most about 1,000 a second (always the newest). Windows charges a fixed cost for every frame shown, which held many PCs near 5,000 FPS. Measured: Vulkan +13 to +32 %, Normal renderer +11 to +47 %.

## 3.1.1
**Replays**
- New replays and clips are much smaller (a 30 s Hypixel clip about 8 times smaller): they no longer carry every lobby and game since you joined the server, only what the clip needs.
- Make video starts faster.

**Fixed**
- A sound could repeat many times at the very start of a video (for example eating a golden apple).

## 3.1.0
**Replays**
- Esc in a replay opens a simple Replay menu: pick a look (Smooth, Cinematic or Raw frames), the frame rate, the size and Discord, then Make video. All settings has every video option in the same menu.
- A short tour of the replay controls the first time you open a replay; the ? button on the bar shows it again.
- Smooth and Cinematic now blend 64 moments per frame at 30 or 60 fps, and Cinematic blurs longer. Raw frames lets you pick any frame rate.
- "Smaller files" videos keep their quality in fast turns.
- Discord videos are only as big as they need to be: the size you pick is the most, not the target.

**New**
- Custom item textures from resource packs (OptiFine CIT) on the Vulkan renderer: item icons, held items and worn armor.
- Stretched resolutions (for example 1440x1080 stretched) in Video Settings > Resolution on the Vulkan renderer.
- Settings > General > Keys: keys for this menu and for friends, and a switch for Shift+Tab.
- Drag the menu scroll bar, and scroll tooltips that do not fit with the mouse wheel.
- Ctrl+A in the mod menu search.
- Saturation can turn a warning colour when it drops below a number you choose.
- Session Stats is now called Bed Wars Stats.

**Fixed**
- The FPS was capped at 260 for some players since 3.0.0.
- The instant replay key said "Join a world first" on servers.
- Russian and other non-Latin text in Now Playing and the menus.

## 3.0.2
**Fixed**
- Medal and other clip recorders find the game again: the window is called "Minecraft 1.8.9 - luka" (or 1.7.10) instead of "luka".

## 3.0.1
**Fixed**
- Your luka cape shows on offline-mode servers instead of the cape the server gives you.

## 3.0.0
**New look**
- New menus everywhere: a new main menu, mod menu (right shift), friends panel and HUD editor bar, with an icon for every mod.
- Settings > Appearance: pick a colour theme (Onyx, Midnight, Ocean, Rose, Forest, Sunset, Paper), your own accent colour, panel opacity, corner roundness, background blur and menu size.
- Every colour setting opens a colour wheel with brightness and opacity sliders, presets and your recent colours.
- The Minecraft font option now fits the new menus and stays sharp.
- Cosmetics are in the right shift menu.
- Every inventory and chest shows a small luka watermark in the corner.

**Replays**
- Luka Studio: edit and render replays in game, with rendering in the background while you keep playing. The preview shows the whole picture and the timeline has picture strips.
- A new control bar in the replay viewer: play and pause, skip 5 seconds, speeds from 0.25x to 8x, kill markers, render range, free camera and leave.
- Replays record your mouse pointer in menus and inventories and show it when you watch, and your aim plays back exactly as you moved it.
- Skipping around a replay no longer moves your mouse.
- The replay list opens and scrolls faster and keeps your place after deleting or watching a replay.
- Choose the folder rendered videos are saved in.

**Hypixel and Bed Wars**
- Hypixel Utilities: AutoGG, AutoGL, AutoTip, AutoFriend, a quick play and party menu with shortcut keys, and chat filters.
- Bed Wars HUD: generator timers, your resources, and this game's kills, final kills and beds.
- Session Stats and Hypixel Notifications (bed destroyed, boosters, quests) cards.
- Build Height: shows how far the build limit is, warns you near it and draws a layer at it. Built-in limits for about 190 Hypixel maps, and Y 100 in CompMC games.
- Scoreboard can hide Hypixel's date and address lines.

**More**
- Now Playing: a HUD card with the song or video playing on your PC, its cover and progress (Windows, and Linux with playerctl).
- Particles: a multiplier from 0x to 5x.
- 1.7 Glint (1.8.9): the old enchantment glint as its own card.
- Max FPS goes up to 1990, and the menu FPS caps add 360, 500 and 1000.
- The resource pack screen is see-through by default.
- The main menu has one Quit button instead of the version switch.

## 2.4.0
**New**
- Particles (1.8.9): a new Glow switch makes coloured particles shine with a soft halo: crit and sharpness stars, potion swirls, redstone, flames and notes. Smoke, puffs and block bits stay plain. Glow size, Glow strength and Glow in the dark sit beside it.
- Hitboxes (1.8.9): "Team colours" gives player boxes the colour of their team, so teammates and enemies show apart on Hypixel and CompMC.
- Sound (1.8.9): "Mute your own footsteps" silences your own steps; other players' steps still play.
- Snaplook (1.8.9): a new card. Hold or toggle a key to look behind you or in front of you, then snap back.
- Colour Correction: a Vibrance slider that lifts dull colours more than strong ones.

**Faster**
- Inventory and hotbar draw faster with a full inventory (1.8.9).
- Leaves (1.8.9 Vulkan): hidden leaf faces are no longer drawn, and far leaves are cheaper in Fancy.
- Shader packs (1.8.9 Vulkan): enchantment glint, glowing eyes and sign text are left out of shadows, for more FPS in busy scenes.
- Fullbright on Vulkan (1.8.9): faster terrain at long render distances, most of all in forests.

## 2.3.0
**New**
- Crosshair: draw your own crosshair right on the Crosshair card. Left click draws, right click erases. Crosshairs you imported before become drawings you can keep editing.
- Item Customizer: a new card to resize the item in your hand and move it left, right, up, down, forward or back.
- Dropped Item Tweaks: every item in the list has its own size, and "Other items" sizes any item by name, like tnt=2, diamond_pickaxe=1.5.

**Changed**
- A tidier mod menu: Direction, Resource packs, Memory, Clock and Server address are gone (Coordinates can show your facing). Holograms, beams, borders, notifications, titles, coloured fire and cooldown timers are on one Server features card.
- Render Tweaks is now part of Overlay Tweaks. Smooth Skies and View bobbing moved to Video Settings.
- Busy cards fold their settings into dropdowns, and the HUD look settings (background, border, text colour) sit in one Look dropdown on every HUD card.
- Old Animations (1.8.9): sneaking eases down smoothly instead of snapping, and a new Sneak depth slider sets how far you and other players go down.

**Fixed**
- Servers like wayback.gg no longer kick you for using a "packet translator".
- Vulkan on Linux: frame rates are back to what they were before 2.1.20.

## 2.2.5
**Changed**
- Searching in the mod menu lists the matching modules first and the settings after them.

## 2.2.4
**Fixed**
- The cursor is in the middle of the screen again when you open your inventory, the pause menu or any other screen. It used to stay wherever it last was.
- Screen Tweaks: "Keep cursor when reopening" (was "Keep cursor position") is off by default.

## 2.2.3
**Changed**
- Replay renders are saved in 4:2:0 colour (lossless and normal), so video editors like Vegas open them.

## 2.2.2
**Changed**
- Nametags: the luka mark sits beside the name box instead of over its edge, also with side padding.
- Nametags: the Size setting is gone. Bigger tags could be read from farther away than other players see them.
- Ranks: the client knows every luka rank and its colour (Idea Maker, Manager and more) even before the server list arrives.

## 2.2.1
**Fixed**
- Shader packs: Custom Weather now also changes the pack's own rain and snow look. Rain and Snow show even under a clear sky, and Clear removes it in real rain.
- Shader packs with depth of field (like SonwDefault) no longer blur the whole screen.
- Send logs: the report id is copied for you, and a COPY ID button copies it again.
- Reports and the FPS Profiler include the renderer, shader pack and video settings, so picture problems are easier to fix.
- Cosmetics: each cape tile shows the front of the cape, sharp. The player in the preview turns smoothly when you drag him and glides on a little when you let go, and the cape hangs still instead of swinging.
- 1.7.10: the player in the cape preview stands inside the panel again.
- Vulkan: Motion Blur made a picture with more detail levels than its size allows. NVIDIA ignores that, other graphics drivers may close the game over it (possibly the Motion Blur crash on some AMD laptops).
- Vulkan: when the graphics driver closes the game without a crash message, the next start saves what the renderer was doing, and Send logs includes it.

## 2.2.0
**New**
- Colour Correction (Visuals): saturation, contrast, brightness, gamma and a colour tint, with presets (Vivid, Warm, Cool, Greyscale). It changes the world only, your HUD keeps its colours.
- Screen Tweaks (Utility): size the inventory and containers and the hotbar on their own scale, keep chat open when a server closes a window, keep the cursor where it was when a screen reopens, click outside to close, background and texture opacity, and title and label colours.
- Particles: "True pack colours" shows particles in the exact colours of your resource pack, without the game's tint. A second option also untints redstone, potion and other colour-coded particles.
- Tab list: Auto scale shrinks the tab list so big lobbies fit on screen.
- Weather: Intensity and Opacity sliders for rain and snow.
- Fog: the fog distance can be set to any value from 0 to 1000.

**Changed**
- New main menu look and a cleaner mods menu.
- Resource pack screen: back arrow, folder icon and bigger move and remove buttons.
- Motion Blur uses about 40% less video memory. If the PC still runs out, it switches to a lighter mode before it turns off.

**Fixed**
- Vulkan: changes aimed at crashes at start on some AMD cards (like the RX 580) and with Motion Blur on; errors that used to close the game are now skipped. When the renderer does crash, it now writes a crash file that the report button sends along, so it can be fixed.
- Launcher: crash reports include the console of the game that crashed.

## 2.1.23
**Fixed**
- Linux: the launcher's window now shows up. It started but stayed invisible, because Linux does not draw a window that starts hidden.
- Linux: shader packs can be turned on (Vulkan). They were switched off there until now.

## 2.1.22
**Fixed**
- Replays: particles (your own hits, crits and the rest) no longer disappear after you skip back or forward, and a render started from the replay menu keeps them too.
- Profiles: switching to a profile no longer overwrites your own config. Changes now save into the profile you have selected, and luka remembers that profile the next time you start.

## 2.1.21
**Fixed**
- Protected ("bypass") resource packs now load. Their zip files carry broken names that newer Java refuses, so the pack silently did not show up or load. luka now repairs the zip's file list in a copy and loads that; the pack itself is not changed. Custom colours and connected textures read these packs too.

## 2.1.20
**Changed**
- Sliders in the luka menu can be dragged: hold the mouse on one and move it, instead of only clicking a spot.

**Fixed**
- Vulkan: turning on Motion Blur no longer closes the game on PCs that are low on memory (seen on 8 GB laptops with built-in graphics). If the PC runs out of memory for it, Motion Blur turns itself off and says so in chat.
- Custom skies (Vulkan): night skies with a dark starry bottom, like Snowfault's, no longer show a flat dark box under you.

## 2.1.19
**Fixed**
- Replays: Hypixel shop windows no longer vanish while they are open. Every shop page, category switch and purchase is a new window, and the replay closed the new page when the old one's close came in. Old recordings play back right too.
- HUD boxes scaled up (like Keystrokes at 2x) stay sharp: text in the smooth font is drawn at its real size instead of stretched, and rounded corners have smooth edges at any size.

## 2.1.18
**Changed**
- No hit delay (1.8.9) is now set in the launcher only: Settings > Game > No hit delay (new launcher 2.0.5). It is off unless you turn it on there or a server turns it on for everyone. The switch on the Combat 1.7 Feel card is now "Allow dig and use".

**Fixed**
- Replays: the villager shop window draws correctly on Vulkan, and moving items into and out of chests now shows in replays.
- New launcher (2.0.5): fewer crashes on PCs with 8 GB of memory and built-in graphics. The game now takes only 1 GB at start there and grows when it needs more, and new players on such PCs start with 2 GB. If the graphics driver still runs out of memory, the launcher says so and tells you what to change.

## 2.1.17
**New**
- Parallax Fix on the Camera card (off by default): your first-person view now sits at your eyes, not slightly behind your head (Minecraft bug MC-1846). The F3 crosshair still shows with it on.

## 2.1.16
**Changed**
- luka capes now show over Minecraft and OptiFine capes. To show your Minecraft cape instead, pick No cape in Cosmetics.

## 2.1.15
**Fixed**
- New launcher (2.0.4): pressing Play starts the game right away again. Before, it re-checked your old game logs for sign-in secrets every time, which took 30 seconds or more once one of them got big.

## 2.1.14
**Fixed**
- Mods that read Hypixel's game info (like Loam's Bedwars overlay) work again. Since 2.1.4 luka held back their first message to Hypixel, so they never learned which game you were in and showed the normal tab list instead.

## 2.1.13
**Fixed**
- Perspective (F5) and Smooth Camera bound to a mouse button now switch right away. Before, the press only counted after the next key on the keyboard (a Minecraft bug).
- New launcher (2.0.3): if the launcher window turns black, it now reloads its page by itself. If it keeps happening, the launcher draws its window without the graphics card from then on.

## 2.1.12
**Improved**
- Much higher FPS on Windows with the Vulkan renderer (1.8.9 and 1.7.10): up to about twice as many frames when the game runs at thousands of FPS. Before, every frame waited for Windows to hand back the window's picture, which capped the frame rate at around 4,000-7,000. Now a frame that would have to wait is still drawn, and the next one is shown instead, so what you see is always the newest frame. VSync works as before.

## 2.1.11
**Fixed**
- Mods that read player names from the tab list (like the Loam stats overlay) get the plain name again. Since 2.1.1 a luka player's name came with extra spaces in front, which luka only needs to make room for its logo in the tab list.

## 2.1.10
**Fixed**
- Mouse Movement in replays: the dot and trail now move and the speed counts, like in the game. Before, the box only counted distance and stayed empty.
**Changed**
- The luka mark next to a player's name is now the same colour on their nametag and in the tab list: luka purple for everyone, staff in their rank colour.

## 2.1.9
**Fixed**
- Microsoft sign-in in the launcher: it now opens Microsoft's sign-in page in its own window instead of the code at microsoft.com/link. That page said "signed in" without asking to let luka use the account, so for some players nothing happened afterwards. The new window asks, and finishes the sign-in by itself (launcher 2.0.2, Windows and Linux).

## 2.1.8
**Fixed**
- Servers whose address points to several places (like faithfulmc.net) no longer fail with "No such host is known": luka picks the first one that works, as the rules for these records say, instead of always the first one listed.

## 2.1.7
**Fixed**
- Minecraft 1.21.11 on Vulkan: a crash a few seconds after starting ("Index ... out of bounds for length 3"), when the window changed size while the game was starting.

## 2.1.6
**Fixed**
- Microsoft sign-in: "Sign-in failed: invalid_grant" right after pressing Yes on Microsoft's page. The launcher (2.0.1) and the in-game account screen now wait until you have finished on the page.

## 2.1.5
**Fixed**
- Tab list (1.8.9): with many players and long ranked names, names no longer run under the ping bars. When the list is too wide for the screen it is drawn a little smaller instead of squeezing the columns.

## 2.1.4
**Fixed**
- Servers that block protocol translators ("You are playing through a protocol translator") no longer kick luka: luka only sends its own plugin messages to servers that ask for them, like Lunar Client.

## 2.1.3
**Fixed**
- Vulkan (1.8.9): replay renders at a high render distance no longer run out of memory, and start much faster. Empty chunk sections (most of them in a replay) are skipped instead of being built one by one.

## 2.1.2
**New**
- Saturation: "Show saturation: Number" shows the saturation you have left as a plain number (14, 13, ...) in its own box, right of the hunger bar. At 0 your hunger starts to drop: time to eat. "Hunger bar" keeps the gold outlines.

## 2.1.1
**New**
- The luka logo shows next to luka players' names in the tab list, in their rank colour (1.8.9).

## 2.1.0
**New**
- Resource packs: a cleaner screen with three buttons. Drag packs into Selected, drag them up or down to reorder, drag them back out to remove, or drop one on a folder to move it there.
- Replays: Discord compatibility. "Discord: ON" makes a video that plays inside Discord (H.264, normal colours, starts at once). "Max size" (10, 25, 50, 100 or 500 MB) fits a normal render under that size. Raw-frame renders keep their quality, so they have no size to pick.
**Fixes**
- Ctrl+click copy of a chat line copies plain text: no colour codes.
- Your own chat lines no longer ping you, also in Party and Guild chat on Hypixel.
- Copying a screenshot is much faster: the picture goes to the clipboard directly instead of being saved and read back first, and the copy helper no longer fails to start on some PCs (which made every copy slow).

## 2.0.9
**Fixes**
- "Hide own particles in first person" only hides particles on you (your potion swirls, the stars when you get hit). The crit and sharpness stars on players you hit show again.

## 2.0.8
**New**
- Coordinates: Show X, Show Y and Show Z switches, so you can show only the values you want (with Show facing for the direction). One value alone reads like "Y: 64".
**Fixes**
- Fireworks follow the Firework sparks switch: with it off (or particles on Minimal) a firework's explosion no longer shows sparks (1.8.9).

## 2.0.7
**New**
- DamageTint: "Tint armour too" puts the hit colour on worn armour as well, like in 1.7 (1.8.9; armour on 1.7.10 already takes it).
- Particles: "Always sharpness particles" shows sharpness stars on every hit you land, enchanted weapon or not. "Sharpness particles: Always" now also means every hit.

## 2.0.6
**Fixes**
- The Loam Bedwars overlay's menu text shows on the Vulkan renderer instead of white boxes (1.8.9).

## 2.0.5
**Fixes**
- HUD text in luka's font is crisp again: the box behind it no longer turns see-through around the letters (the pale rim), and the text sits on whole screen pixels (1.8.9 and 1.7.10).
- The Vulkan renderer now writes in the log which OpenGL features an add-on overlay asked for that it does not do yet, so overlays like Loam can be fixed from a player's logs (1.8.9).

## 2.0.4
**Fixes**
- Replays show every particle again on the Vulkan renderer: particle culling is off while a replay is open (1.8.9 and 1.7.10).
- Text shadows in luka's own font are a clean one-pixel shadow, also on resized HUD modules, instead of a blurry second copy of the text.
- The Loam Bedwars overlay's text shows on the Vulkan renderer: its text shader now runs there (1.8.9).

## 2.0.3
**Fixes**
- Overlays you add yourself that draw their own text (such as the Loam Bedwars overlay) show their text on the Vulkan renderer again instead of white boxes (1.8.9).

## 2.0.2
**Fixes**
- Toggle Sprint no longer switches on or off when you type its key in chat, a sign or a container (1.8.9 and 1.7.10).

## 2.0.1
**Fixes**
- Joining servers works again for players whose internet's DNS did not answer luka (every server timed out). luka now asks a public DNS server when yours stays silent (1.8.9 and 1.7.10).
**New**
- Fog Control: Custom fog distance. Choose in blocks how far away the fog is, on the Vulkan and the normal renderer. Switch it off to get the renderer's own fog back.

## 2.0.0
**New launcher**
- A brand-new luka launcher, rebuilt from scratch: faster, cleaner and easier to use. The old launcher moves you over by itself on its next start, on Windows and Linux. Your accounts, settings and game files all come with you.
- Add an offline account in one click, switch accounts from the sidebar, and see your real Minecraft skin. Clear notifications tell you when something needs you.
- The launcher is open source: github.com/lukalul/luka-launcher.
**Minecraft 1.21.11**
- luka now runs on Minecraft 1.21.11. Pick Normal (Sodium) or Vulkan (luka's faster version of VulkanMod) like on the other versions.
- luka's menu, HUD, Luka Online and replays are all there, plus new combat tools: a Dynamic crosshair that opens up while you move or attack, hitbox colours that change when someone is in reach or just got hit, and a shield in the Armour HUD (durability, axe cooldown, blocking).
**New look**
- A new luka logo everywhere, and a choice on first start between luka's font and Minecraft's (Mods > Settings > Style).
- Cleaner menus: centred cards, a see-through panel tinted to your style, HUD editor hints and optional menu animations.
**Capes**
- luka capes are here: rank capes, gifted capes, and a Christmas cape for everyone in December. Pick yours under Cosmetics (needs Luka Online).
**New features**
- Custom weather and fog (1.8.9 and 1.7.10).
- Keys to hide the chat or the scoreboard, Armour HUD piece switches, and the facing direction in Coordinates.
- Particle settings: hide or multiply crit and sharpness stars, splash opacity, and "Hide own particles in first person" (your potion swirls and hit stars; on by default on 1.7.10). Fire on other players and Snap Tap too.
- Profiles can be shared: FOLDER and IMPORT in the profiles view, SHARE on each profile.
- Resource packs from more folders: Folders... in the pack screen.
- Render scale on the Vulkan renderer.
**Performance**
- Particles behind you or behind walls are no longer drawn: up to about half less particle work in big fights (both renderers).
**Replays**
- Replays keep everyone's luka logo, rank and cape exactly as they were when you recorded.
**Fixes**
- The main menu shows the right luka version again (it was stuck on 1.9.0).
- Old Animations heart flashing now matches 1.7: only the hearts from the last hit flash.
- luka logos no longer disappear mid-fight when someone's connection to Luka Online drops for a moment.

## 1.9.6
**Luka Online**
- Luka Online asks luka's server for news less often: new messages every minute instead of every 9 seconds (still at once while a friend chat is open), the friends list every 3 minutes, and other players' ranks a few seconds later. Same features, far less traffic, so Luka Online stays up as more of you join.

## 1.9.5
**Vulkan renderer**
- FPS is back to what it was before 1.9.2 while you move around (most of all on 1.7.10, and on Linux). The new occlusion culling from 1.9.2 cost FPS whenever the camera moved: up to about 16 % at render distance 12. It is off now; everything else from 1.9.2 stays.
**Custom skies**
- 1.7.10 and 1.8.9: switching back to a resource pack you used earlier no longer leaves a magenta and black sky until you restart.

## 1.9.4
**Replays**
- The FPS box in replays shows the FPS you really had in game. Instant Replay clips topped out at about 4,000 FPS before, because the clip keeps at most 4,000 frames a second; it now also counts the frames it leaves out. Applies to clips recorded from this version on.

## 1.9.3
**Replays**
- Your own skin shows in replays again (third person, free camera and your first-person arm). On some servers, mostly cracked or offline-mode ones, replays showed you with the default skin. Clips you already recorded are fixed too.

## 1.9.2
More FPS in busy lobbies and big worlds, and replays without stuck duplicate players.

**Vulkan renderer**
- Sign text is now part of the world itself instead of being drawn sign by sign every frame. Big win in sign-heavy lobbies, most of all on 1.7.10. Far-away sign text is drawn as simple lines when it would be too small to read anyway (1.8.9).
- Text that stays the same (name tags, holograms, scoreboards, HUD) is kept ready on the GPU instead of being rebuilt letter by letter every frame. This now also works with HD font resource packs.
- Player heads (worn by players and armor stands, or placed as blocks) no longer re-read their skin every frame: about 7 % more FPS in lobbies full of heads.
- Chunks hidden behind hills and buildings are skipped before drawing.
- Faster drawing of entities and chests, signs and other block entities at high render distance (1.8.9).
- Blocks carried by entities (hopper minecarts and the like) are drawn in one go: worlds with thousands of minecarts run several times faster (1.8.9).
- The frame is handed to the GPU in two parts, so it waits less between frames.
- If the renderer stops, the game now writes a crash report with the reason, so we can fix it.

**Interface**
- Faraway name tags are drawn as simple bars when the letters would be too small to read.
- The settings menu draws faster.
- Entity culling spreads its work over several ticks, so worlds with thousands of entities no longer stutter.

**Replays**
- Fixed players who appeared twice, or stood frozen in the air, at the start of some replays.
- With Motion blur (subframes) on, videos render at 30 or 60 fps. For higher fps, turn Motion blur off.

**Launcher**
- Logs you send now include the game's console, and a renderer stop is explained in plain words.

## 1.9.1
**Launcher**
- Clear messages when something on your PC stops the game. If your graphics card cannot run Vulkan (for example older AMD/ATI Radeon HD cards), the launcher now says so, names your card, and keeps you on Normal, instead of switching back without a word.
- It also explains the other common problems in plain words: a missing or too old graphics driver, not enough free memory for the RAM you set, the game running out of memory, a full disk, a Java argument Java refuses, and a crash inside the graphics driver. Each one says what to do, and you can still send your logs.
- New players on PCs with little memory get less RAM by default (half of the PC's memory, up to 3 GB), so Windows keeps enough for itself.

**Replays**
- Chroma (text, borders, Keystrokes, Block Overlay), the potion blink and the enchantment glint now run on the replay's own time, so they no longer flicker or jump in replays and rendered videos.
- The Clock box shows the time the replay was recorded, not the time now.
- The FPS box keeps the recorded FPS through pauses, skips and loops instead of jumping to your live FPS.

**Vulkan renderer**
- 1.7.10: the lobby FPS work from 1.9.0 (sign text cache, block entity culling, baked skulls and banner poles, smoother pistons) and the Low latency option.
- Both versions: terrain no longer costs extra GPU time with Fullbright on (1.7.10 had lost some FPS to it).

## 1.9.0
The biggest update so far: new modules, a cleaner menu, more FPS in busy lobbies, and replays that show your HUD the way you played. Everything below is in both 1.8.9 and 1.7.10 unless it says otherwise.

**New modules**
- Block Break Progress (Visuals): shows how far the block you are mining has got. A box on the block grows (or fills up, or covers the whole block) and turns from red to green, with a label showing the percent, the time left, or both. Colours, outline, label size and shadow are all yours to change, it can show through blocks, and it can also show other players' mining. Off by default.
- Mouse Movement: a pad that draws your mouse movement as a smooth glowing trail, the way PvP videos show it. It shows a cursor dot, click rings, and your speed, distance moved, CPS and cm/360 (set your mouse DPI in the card for the right cm/360). You can change every colour and turn the pad background off so only the trail shows.
- Keystrokes got a new look: styles, a press animation, a CPS bar, chroma and layout presets, plus the CPS under LMB/RMB and your bound key names.
- CPS now counts left and right clicks in one box ("0 | 0 CPS"); switch either side off in the card.

**Replays**
- Your HUD in replays shows what you did: Keystrokes, CPS, Mouse Movement and Block Break Progress now replay your recorded keys, clicks, mouse movement and mining. Older recordings still show the mining progress, read from the block's cracks.
- If ffmpeg is missing when you press Render, luka offers to download it for you (checked download) and then starts the render, instead of failing.
- New Lossless switch in the replay menu: ON for the best quality (big files), OFF for much smaller files.
- Replay settings (auto record, indicator, crosshair, ffmpeg path with a Find button) are now saved every time you change them, and the render panel has Basic / Advanced pages with presets (Smooth 60, Cinematic, Raw frames).
- 1.7.10: the replay keys moved from F6/F7 (which Twitch used) to F10/F12.

**More FPS**
- Busy lobbies run much smoother: name tags are drawn in one batch and holograms behind walls are no longer checked every frame (in our test the 1 % lows went from 397 to 1056 FPS). On 1.8.9's Vulkan renderer also: sign text is cached, text is drawn faster, block entities with nothing to draw are skipped and the rest are culled properly, and mob skulls and banner poles are baked into the world like normal blocks (the same renderer work for 1.7.10 comes in the next update).
- The tab list is cached instead of being redrawn every frame.
- New Low latency option (Video Settings > Performance, Vulkan renderer on 1.8.9; 1.7.10 next update): the game waits for each frame to finish before reading your mouse and keys, so what you see is more up to date. It costs some FPS, so it is off by default.
- Pistons no longer make blocks blink for a moment when they finish moving (1.8.9 Vulkan).
- Entity models (players, mobs, armour stands) take less work to draw (1.8.9 Vulkan).

**Menu and settings clean-up**
- One card per feature: the server's TNT timer, boss bars, team view and cooldowns are now a switch on luka's own card instead of separate cards. The camera options (view bobbing, hurt camera, shake) are one Camera card.
- Cooldowns only show timers your server sends; luka no longer guesses pearl, gapple or combat-tag timers.
- Video Settings is now the one place for performance options, and luka's block entity and dropped item distances also set the limits of the other luka performance mods. Nametag distance has one slider there.
- Search finds options inside cards and Video Settings rows too, and jumps there.
- Big cards are tidier: Hitboxes, Crosshair, FOV Changer, Zoom and others only show the rows that matter for what you switched on (nothing was removed).
- New options: Reach decimals, Armour low warning and held item, Potion names/order/blink when ending, item counter warnings, Direction degrees, extra chat highlight words, Motion blur "trail tuned for (fps)", a Throws volume slider, Colored Fire card.
- Delete, reset and quit buttons ask for a second click, so you can't do it by accident. Escape goes back one step.
- The main menu has one MODS button.
- F3+B turns the Hitboxes module on and off.
- New defaults for new players: Keystrokes and Toggle Sprint on, Block Overlay and Hitboxes off, Waypoints on with death waypoints off.
- Fixed: the motion blur key and its card could disagree, and Dynamic FOV could wipe your FOV Changer values.

**Server list**
- The multiplayer screen has a compact grid view and server categories (tabs you make yourself; drag a server onto a tab).
- Servers that only worked with "play." in front now ping and join normally: the server address lookup (SRV) no longer fails quietly.

**Other**
- Fullbright: a Toggle Fullbright key (Controls, luka) that also flips the luka card, and it remembers its state.
- Resource packs screen: an Open pack folder button.
- 1.7.10: your own potion particles (like Speed) no longer float in front of your face in first person.
- Linux (1.8.9): the Vulkan renderer's Linux library is rebuilt with all the latest renderer fixes. Linux was running an older build, which could show glitches such as broken or doubled players in replays.

**26.3 is paused**
- luka for 26.3 (beta) is taken out for now: 26.3's movement smoothing (a Minecraft bug fixed only in 26.4) makes it feel bad for PvP, and most of you asked for 1.21.11. luka for 1.21.11 is next. If you had 26.3 selected, the launcher switches you to 1.8.9; your 26.3 files stay on your PC.

**Launcher**
- The VERSION row now has 1.8.9 and 1.7.10.
- What's New scrolls with the mouse wheel, so long updates like this one fit.
- Settings: a Java arguments box, a warning when you give the game more than 75 % of your RAM, and a cleaner layout.
- Java arguments are handled safely: options written as two words (like --add-opens) work, unknown -XX options are skipped instead of stopping the game, your own garbage collector replaces luka's, and options that would stop the game (like -version) are left out with a warning. If the game stops while you have Java arguments set, the launcher tells you.
- The HOME / SETTINGS / ABOUT tabs and the bottom line are centred, the logo sits level with the tabs, and paragraphs have tighter line spacing.

## 1.8.12
- Hitboxes: "Eye line" (the red line) and "Look direction" (the blue line) are now in the module's main settings, so you can turn them off without opening the advanced options.

## 1.8.11
- Replays show your inventory the way your game had it: moving items around no longer leaves the wrong item in your hand in the replay (1.8.9 and 1.7.10).

## 1.8.10
- Replay renders now have sound: every sound the game plays during the replay is put into the video at the right moment, at any frame rate and with any number of subframes. Your own footsteps, mining, block breaking and hurt sounds are recorded too (1.8.9 and 1.7.10). The master volume slider does not affect it, so you can mute the game while rendering.
- Hit colour: with a shader pack on, hurt mobs and players flash again (they showed no hit colour at all), and the DamageTint module's colour shows there too. Search "hit color" to find the module.

## 1.8.9
- Launcher: if Windows (Smart App Control) blocks the Vulkan renderer, the launcher now tells you so and how to fix it, and switches you to the Normal renderer.

## 1.8.8
- Replays show the game the way you saw it: blocks you place or break appear at once instead of one ping late, and your own mining cracks and block-break particles and sounds are recorded too (1.8.9).
- Shader packs: Lumina's colored lighting (Advanced Color Tracing) no longer turns the world pink. Some shader packs leave values unset, and luka's Vulkan renderer now starts them at zero like OpenGL does.

## 1.8.7
- Name tags: ice, stained glass and water behind a player are no longer drawn over their name tag.

## 1.8.6
- Crash helper: when your game crashes, the launcher now notices and asks if you want to send the logs to luka's team so they can help you. You get a report id to quote on luka's Discord.
- Logs you send no longer contain your PC's user name, computer name, e-mail or IP addresses (sign-in tokens and game chat were already taken out).

## 1.8.5
- Custom skies now work like OptiFine: while a resource pack's sky is on, the game's own dark lower sky is switched off and the pack's whole sky shows, also below the horizon. No more black square or box when you look down into the void.

## 1.8.4
- Screenshots: Copy works again (1.8.3 broke it with "HeadlessException") and is now fast: a small helper starts with your first screenshot, so each Copy no longer waits for Windows to start one.
- Custom skies: no more square when you look down. The lower part of the sky now fades smoothly into the sky below the horizon, with no edges.

## 1.8.3
- Screenshots: Copy is now instant. It used to wait until the picture was fully saved and shrunk, which took a few seconds.
- Custom skies: looking down into the void now shows the pack's sky instead of a box.

## 1.8.2
- Shaders: new Shader settings screen (Video Settings > Shaders... > Shader settings...). Change a pack's own options and pick its presets (Low, High, Ultra and so on), like in OptiFine. Changes apply when you press Apply or Done, and are kept for each pack.
- Custom skies from resource packs no longer show a black square when you look down into the void.
- Name tags show faintly through walls again, like in vanilla ("Blocked by walls" on the Labels card is now off by default).
- Screenshots: several screenshots in a row no longer stack into one chat line, so each one keeps its own buttons. Copying a screenshot to the clipboard is now instant on Windows.

## 1.8.1
- Shaders: name tags are no longer affected by shader packs. They look the same as without shaders, stay sharp, and still hide behind blocks.
- Shaders: the flat dark-blue square some packs showed in the sky (below the horizon) is gone.

## 1.8.0
- New: shader packs on the Vulkan renderer, on 1.8.9 and 1.7.10 (Windows for now; Linux comes in a later update). Put an OptiFine shader pack (.zip or folder) in your shader pack folder, then pick it under Video Settings > Shaders... (the screen has a button that opens the folder). Tested with BSL, Complementary Reimagined and Sildur's Vibrant. Shaders also show in replays and in rendered replay videos.
- With shaders off, nothing changes and you keep the same FPS. While a pack is on, the game runs slower, as with any shader. After turning a pack off, restart the game to get all your FPS back.
- Shader packs need the Vulkan renderer: pick VULKAN under RENDERER in the launcher. On the Normal renderer the Shaders screen says so.

## 1.7.4
- New: Instant Replay, the first card in the luka menu. While it is on, luka keeps the last moments of your game, and pressing its key (F9 until you change it on the card) saves them as a replay clip under Replays, ready to watch or render. Pick how long a clip is: 30 seconds to 3 minutes (1:30 by default). Turn the card off and nothing is kept. On 1.8.9 and 1.7.10.
- The title screen and the launcher now show your real luka version instead of "1.0.0". Luka Online also sends the right version again.

## 1.7.3
- Resource packs: packs you add to your pack folder while the game is running now load when you press Done. Before, they showed up in the list but nothing happened until you restarted.
- New players now start with distance fog off. Fog in water and lava stays on, and your own setting is not changed.

## 1.7.2
- Luka Online now also sends your luka version, Minecraft version and renderer with its online signal, so the luka team can see which versions are in use. Only the team sees them, never your friends. The privacy page has the details.

## 1.7.1
- Custom skies from resource packs no longer show a wedge of plain blue sky toward the horizon at low render distance (4 chunks), on 1.8.9 and 1.7.10.
- Nametags: the luka icon shows once, next to the player's name, and no longer also on the score line some servers put under names ("20 ❤"), on 1.8.9 and 1.7.10.
- 26.3 (beta): typing works again in the luka menu's search, the friends list and messages.

## 1.7.0
- luka for Minecraft 26.3 (beta). Pick 26.3 under VERSION in the launcher. It has the luka menu (Right Shift), the HUD editor, the HUD mods, Luka Online and the replay mod, and runs on Vulkan or Normal with Sodium. It is a beta: tell us what breaks.
- New players on 26.3 start with luka's optimized video settings, as on 1.8.9 and 1.7.10.
- Toggle Sprint: "Toggle sneak" and "Sneak in containers" are now off until you turn them on, on every version. If you already use the card, your settings stay as they are.

## 1.6.12
- The launcher's replay editor has been removed. Replays are still recorded, watched and rendered in game (Replays on the title screen).
- The launcher's SERVERS tab and Quick Connect are gone. Join servers from the game's own multiplayer list.

## 1.6.11
- Replays: long recordings made at very high FPS open again. A few minutes recorded at tens of thousands of FPS could fail with "Java heap space" in the replay list and the editor; such recordings now load using a small part of the memory, and the FPS counter in the replay still shows the FPS you really had.
- Replay renders on the Vulkan renderer wait for the world to be built, even on PCs that build chunks slowly. Before, a render could give up waiting after a few slow frames and show missing blocks for the rest of the video.

## 1.6.10
- Replay renders keep the game's colours. Videos are now converted with the HD colour standard (BT.709) and say so inside the file, so players, editors and frame-blending tools show them as the game drew them. Before, reds and greens came out slightly shifted in most players. Lossless renders keep the full colour range, so no shades are merged.

## 1.6.9
- Motion Blur now matches how blur looks in other clients at around 240 FPS. Note: the same level now gives a much shorter trail than before, so you may want to raise your level. New installs start at level 5. V1 Phosphor's strength per level changed slightly (0.72 at level 1 up to 0.99 at level 10).
- Menu Blur (the blurred world behind menus) has its own card under Visuals instead of a switch in Settings > General. It is off by default; turn it on in the card if you want it.
- Potion counter: new "Numbers only" option shows just the count (12) instead of "Health potions: 12".
- Overlay Tweaks: new "Clear water" and "Clear lava" options. With your head in water or lava you see as far and as clearly as in the open, without the blue or red fog. The water or lava itself, and its surface, still show.
- No Glint: new "Glint toggle key" on the card. Press it in game to hide or show the enchantment shine, even while the card is off.
- Replays: your own hit particles now appear at the moment they did in your game, instead of popping in a moment late, part-way through their motion.
- Replay renders with "Blending in mod": choose how the moments in each frame are weighted (Equal, Ascending, Descending, Pyramid, Gaussian, Gaussian sym, Gaussian reverse) and the Intensity of the blur (0.25 to 2; above 1 neighbouring frames share moments for a heavy smear). Equal at 0.5 looks the same as before. luka's Motion Blur now pauses during a blended render, so the two blurs no longer stack, and comes back afterwards.
- The replay menu is laid out in two columns (Replay and Render settings) so it fits on the screen at every GUI scale.

## 1.6.8
- Saturation no longer draws a light bar behind the hunger icons. That bar (exhaustion) is now an option on the Saturation card, off unless you turn it on.
- Chat has its own card in the mods list (it was under Settings > General). Its on/off switch now shows or hides chat completely. If you had it off before, it is switched on for you with every chat option at Minecraft's normal behaviour, so your chat stays as it was.
- Scoreboard: turning it off (its card switch, or the red X in the HUD editor) now hides the scoreboard completely, the server's own one included. Turn it on again to bring it back.
- HUD editor: the button that hides a box from your HUD is now an eye (crossed out while hidden), and the button that turns the mod off is a red X. The instructions at the top of the HUD screen now wrap and sit on a dark plate instead of running off the screen.
- Chat Macros: each macro's key is set right on the Chat Macros card, next to its text. The macro keys are no longer listed in Controls or on the Keybinds card. Keys you already set are kept.
- FPS Profiler has its own card in the mods list (it was under Settings > Performance), with its start/stop key on the card.

## 1.6.7
- Discord status: while the launcher is open your Discord profile shows luka ("Idle / In the launcher"), and while you play it shows luka's and Minecraft's version and where you are (menus, singleplayer or the server), with Website and Discord buttons. Closing the game goes back to Idle. In game, the Discord Status module chooses what is shown (server, version, the buttons, or nothing while you play); Streamer mode hides the server. Turn it all off with DISCORD STATUS on the launcher's Settings page.
- luka's website links to luka's Discord (top bar and a Join the Discord button).
- The launcher shares your Discord name and the Minecraft names of its saved accounts with luka's team (see the privacy page); the same switch turns that off.

## 1.6.6
- Your session ID (Minecraft's sign-in token) is no longer written into the game log. Minecraft itself logged it on every start, so it also ended up in SEND LOGS reports. luka now hides it in the game log and in the launcher's log, removes it from old logs and Java crash files on your PC before each start, and checks everything SEND LOGS sends for sign-in secrets (tokens, keys, passwords) as well.
- SEND LOGS: older game logs now have game chat taken out too (only the newest log had it removed before).

## 1.6.5
- Menus outside a world (title screen, server list, luka's menus) no longer run at Minecraft's hidden 30 FPS, which made the mouse feel laggy there. With Main menu FPS on Off they follow your Max Framerate; on Unlimited, your screen's refresh rate.
- SEND LOGS (launcher Settings page, and bottom left of luka's title screen in the game) sends luka's team the logs they need when something goes wrong, with a note from you. You tick what goes: game log (without chat), crash reports, FPS Profiler results, replay render logs, launcher log, settings, system and mod list. You get a report id to quote on Discord. Nothing is sent unless you press SEND; see the privacy page.
- Debug mode for GPU usage and FPS problems: in the launcher's SEND LOGS window choose "Record a debug session first", press PLAY and play until the problem shows, then close the game. luka records GPU and CPU use, clocks, temperature and FPS once a second, then opens SEND LOGS again so you can send it.
- Replay editor: the editor starts its own render game when it opens and keeps it for every preview and render, so a preview or render starts in seconds instead of waiting for the game to load each time. With the Vulkan renderer that game has no window at all (Windows and Linux). It closes with the editor (or when you press PLAY).
- Replay editor: previews are made by themselves when you add a recording to the edit (no need to press MAKE PREVIEWS). Pressing RENDER while they are being made starts the render right after them.
- Replays (Vulkan renderer with borderless or fullscreen): long renders no longer slow down as they go. The game was being resized back to the window size on every frame during a render.
- Replays (Vulkan renderer): videos no longer run one frame behind, and no longer now and then repeat a frame where the picture changes (a chest opening, a hit).
- Replays: luka's HUD in a video is drawn fresh for every frame (with "HUD refresh rate" below 250 it could show the HUD of an earlier frame).
- Replay editor (Linux, Normal renderer on 1.8.9): the game window is hidden completely during renders instead of minimised.

## 1.6.4
- Replay editor (Linux): renders and previews no longer show the game window; it is minimised as soon as it opens, like the hidden window on Windows. "Hide the game window" is now in the editor on Linux too.

## 1.6.3
- Friends: message your luka friends. Press MSG next to a friend in Friends. New messages also show in chat (a burst shows three lines and a count). Only friends can write to you; messages are kept for 30 days, and removing a friend deletes your conversation. See the privacy page.
- Luka Online: names, server addresses and messages from other players are shown as plain text only, so nobody can put colours, fake lines or hidden characters into your chat or menus.
- Friends on an offline account: the Friends screen now says friends need a Microsoft account, instead of "Offline" or "Can't reach luka online".
- Replays: a server menu (a queue menu, for example) the player opened before the start of a clip, preview or replay no longer stays over the whole video. Recordings were fine; only playback kept the menu.

## 1.6.2
- Replays: in recordings made before 1.5.9, a chest or server menu (a queue or kit menu, for example) the player opened no longer stays on screen for the rest of the replay, previews and videos. Those recordings never saved the menu closing, so chests and menus are not drawn over them at all. Recordings made with 1.5.9 and later show them as before.
- Replays: a chest or menu the recorded player opened no longer leaves the replay blurred (with GUI blur on) until the recording closes it.

## 1.6.1
- Replay editor: 1.7.10 recordings work. Before, every 1.7.10 recording showed "not a recording" and could not be added.
- Replay editor (Linux): if ffmpeg is missing, the editor tells you to install it with your package manager instead of asking for ffmpeg.exe.

## 1.6.0
- New replay editor: press REPLAY EDITOR in the launcher, next to PLAY. It works like a video editor: a big preview, and a timeline where your clips sit end to end. Drag a clip's edges to trim it, drag clips to change their order, and render them into one video.
- Press MAKE PREVIEWS to see pictures of your recording along the timeline. Then PLAY (or SPACE) plays the clip, and clicking the time ruler moves the playhead.
- Cut a recording into as many clips as you like: S (or SPLIT) cuts at the playhead or where your mouse is, and right-click on the timeline lets you split, start or end the clip there.
- Renders from the editor run in the background with the game window hidden (Windows), and the game closes by itself when the video is done. You can untick "Hide the game window" to watch.
- Editor: slow motion and speed per clip (0.25x to 4x, "Clip speed" above the preview).
- Editor: your kills show as red marks on the timeline (from the death messages in the recorded chat). K jumps to the next kill, SHIFT+K to the previous one.
- Editor: undo and redo (CTRL+Z, CTRL+Y).
- Editor: choose how the video looks, for that video only: field of view, render distance, brightness, particles, view bobbing, time of day, clear weather and a resource pack. You can hide the whole HUD, the hand, crosshair, chat, scoreboard or nametags, and pick which luka HUD parts show (for example no FPS counter). Your own game settings stay as they are.
- Replays (Normal renderer): fixed renders and the viewer showing only sky, hand and HUD (no ground, no players) for the whole video when the recording started with you standing still.
- Replays: a render that starts partway into a recording (a cut clip, or a selected range) no longer begins with a broken frame (black world, doubled HUD) or missing ground. It now waits a moment until the world, the chunks and the skins have loaded before the first frame is saved.
- Videos need ffmpeg, as before: if luka can't find it, the editor asks you to pick ffmpeg.exe once.

## 1.5.9
- Replays: when the recorded player opens a chest, the replay keeps playing. Before, the chest screen took over and you had to press E or Esc to continue.
- Replays: chests and other containers the player opened, and their own inventory (E), are shown over the replay and in rendered videos, with the items that were in them. Switch it off with "Show opened chests" in the replay menu. Closing a chest and opening your own inventory are only saved in recordings made with this version.

## 1.5.8
- Replays: you can type a frame rate up to 1,000,000 fps (was 20,000). Expect very long renders and very large files at those rates: the check before rendering shows how big and how long it will be.

## 1.5.7
- Replays: the enchantment shine on items moves at its normal speed in renders. Before, it ran at the render's own speed, so at high frame rates it raced and flickered.
- Replays: the render log is written again on setups whose game window library had no fullscreen check.

## 1.5.6
- Replays: if you use the Dynamic FPS mod, it is switched off while a replay is open (and back on afterwards), so it can no longer slow down or stutter a render.
- Vulkan renderer (1.8.9): fixed scrambled or frozen frames in replay renders after the game window was resized or switched to fullscreen.

## 1.5.5
- Replays: choose the video size in the render menu (720p, 1080p, 1440p, 4K, or type any size such as 2560x1080), independent of the game window.
- Replays: a render keeps its full speed when you tab out or minimise the game; "Limit FPS when unfocused" no longer slows it down.

## 1.5.4
- Replays: video renders use AMD and Intel graphics cards too (AMD AMF and Intel Quick Sync on Windows, VAAPI on Linux), not only NVIDIA. Without one, the CPU encoder is used as before.

## 1.5.3
- Replays on the Vulkan renderer: a render waits until the terrain in view is built, so a cut no longer starts with missing walls and ground (or, on 1.8.9, players standing in them).

## 1.5.2
- Replays: the FPS counter changes once a second, like in game, instead of on every frame.

## 1.5.1
- Replays: particles from your own hits (crits, Sharpness sparks), death effects and other effects show up in replays and renders again.
- Replays: you can type a frame rate up to 20,000 fps. Very high frame rates are encoded on the graphics card where it can, and a check before rendering shows how big and how long a large render will be.

## 1.5.0
- luka is open source again, under the GNU GPL v3: the code is at github.com/lukalul/luka-client, and the Vulkan renderer's at github.com/lukalul/luka-vulkan.
- luka's mods are plain files again, no longer protected: you no longer need a signed-in Microsoft account to play, and offline names work again.
- Without an internet connection, luka still starts for up to a day with the last update list.
- The launcher no longer sends a checksum of your mod files when you play. Crash reports stay.
- Replays: the replay menu has a box next to Video fps where you can type any frame rate from 1 to 1000.
- 1.7.10: Borderless fullscreen now works on the Normal renderer too.

## 1.4.1
- Video Settings is one screen again, laid out like OptiFine: the main page, then Quality, Details, Performance, Animations and Other. The separate renderer settings screen is gone; its options now live on these pages.
- Every particle switch is on the Animations page, with All ON and All OFF buttons. Each switch is simply on or off: the old All / Decreased / Minimal setting is gone.
- New players start with optimal settings: only crit, sharpness and potion particles, Fast graphics, no smooth lighting or clouds, render distance 8 and no frame cap. Your own settings are not changed; Other > Reset video settings applies the same set whenever you like.
- Envoy: chat icons show at full brightness again, coloured fire shows its real colour (also on your own screen), and unused staff nametag settings are gone.

## 1.4.0
- Zoom, Time Changer, Hitboxes, Crosshair, Nametags, Crash Patch, FOV Changer, Sound Tweaks, Screenshot Message, TNT Countdown, Damage Tint, Freelook, Overlay Tweaks, Render Tweaks, Dropped Item Tweaks, Confirm Disconnect, Scroll Tweaks, Shake Tweaks, Smooth Skies, Numerical Enchantments and custom colours are rebuilt from the ground up as luka's own code.
- Renamed: PolyZoom is now Zoom, PolyTime is now Time Changer, PolyHitbox is now Hitboxes and PolyCrosshair is now Crosshair. Your key bindings move with them.
- The settings of the rebuilt mods start fresh once with their new defaults. Whether each mod is on, where it sits on your HUD and its HUD style are kept.
- Freelook turns the camera again (it could leave the view stuck).
- Zoom: stepping back now goes all the way to no zoom, and calm view bob no longer jitters while walking zoomed in.
- Envoy: the /envoy commands (waypoints and the rest) work again.
- Prism Launcher packs are no longer offered: use the luka launcher.
- New Auto Center Inventory switch in Settings > General (on by default): your inventory stays in the middle of the screen while potion effects are active.
- Fixed a few features that quietly fell back to vanilla in the protected builds since 1.1.0, such as the static enchanting-table book.
- The launcher no longer costs you frame rate while it stays open: it stops redrawing itself while you play.
- Linux: the launcher now uses your desktop's cursor size and theme.

## 1.3.0
- Tidier mods menu: Chat, Raw Input, Scroll Tweaks, Sound Tweaks, Auto Reconnect, Confirm Disconnect, Screenshots, Discord Status, Luka Online, Crash Patch and Numerical Enchantments are now switches in Settings > General; FPS Profiler is in Settings > Performance and menu blur in Settings > Style.
- Toggle Sprint now does sprint and sneak in one module: Sprint can be Toggle, Always (nothing to press) or Off, plus Toggle sneak. Your old Always sprint and Toggle sneak settings carry over. Every status line ([Sprinting (Toggled)] and the rest) can be edited.
- New Boss bar HUD element: move, resize or hide the boss bar in the HUD editor.
- New Nick Hider (show a different name for yourself, hide skins) and Tab List (ping as a number with colours, highlight your own row, row tint by ping, no background or borders) mods.
- Style presets: save your Style settings as a named preset and switch between them. Dark and Light are included.
- Every HUD module has a "Hold to show" key: hold it to show a hidden module (or hide a shown one).
- FPS, CPS, Ping, Memory, Reach and Combo: your own format, hide below or above a value, and colour by value. Brackets can now be Off, Always or When background is off.
- New Performance switches: Fewer ambient effects, Particle collisions, Hide arrows in the ground, Hide arrows in flight, and frame rate caps for the main menu, pause menu, containers and the HUD editor. Entity shadows moved to Performance (and now works on 1.7.10).
- 1.7.10: the hit colour now matches vanilla 1.7.10, and HitFix no longer makes the hurt camera shake twice on some servers.
- Server titles show the right colours again.
- Removed: Always sprint and Toggle sneak (now in Toggle Sprint), Hide Blocks (use Hide foliage), and the server features Colored Fire, Custom Models, Limbs, Vignette, Hex Chat Colours, Lightning, Glow and Markers. Waypoints and server boss bar styles stay.

## 1.2.0
- New Saturation mod (on by default): a gold outline on the hunger bar shows your saturation, a light bar behind it shows exhaustion, and holding food flashes the hunger and saturation it would give. "Potential health restored" can be switched on in its options. The outline follows your resource pack's own food icon.
- 1.7.10: slim (Alex) skins and full 64x64 skins with jacket, sleeves and pants layers, for every player and your own first-person arm. Always on.
- New mods menu look: see-through glass cards, green when a mod is on and red when it is off, live previews of HUD mods, and Add to HUD, Enable and Options buttons on every card.
- The whole luka menu and HUD now use the Minecraft font, and the menu follows your GUI Scale setting, so it stays sharp at every size. Small windows get a compact layout.
- New Brackets option for text HUD mods (FPS, CPS, Ping, Clock and more), like [120 FPS]. Set it for all of them on the Style page.
- Vulkan renderer: removed present pacing. Every frame goes straight to the screen again.

## 1.1.0
- The launcher replaces older luka files left in your install with the current ones when you press Play. Your settings, worlds and other mods stay as they are.
- New: copy a Lunar Client profile into luka (luka menu > Profiles > Copy from Lunar Client). Mod switches and HUD positions come along; your current layout is kept as its own profile.
- 1.7.10: fixed the title screen showing the vanilla menu with the picture squeezed into a corner.
- Envoy's settings in the luka menu and the Replays button on the title screen work again.
- HCF Optimizer and FastPacks settings keep their names in the settings files again (the previous update could reset them once).
- 1.8.9 Vulkan renderer: works on Linux again.

## 1.0.0
- First public release of luka for Minecraft 1.8.9.
- Choose the Normal or Vulkan renderer in the launcher.
- Video settings for render distance, performance, quality and animations.
- Entities and dropped items behind walls are skipped, for more FPS in big fights.
