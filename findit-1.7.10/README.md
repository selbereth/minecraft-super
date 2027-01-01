# FindIt with group search (patched pack mod)

The pack's [FindIt](https://github.com/GTNewHorizons/FindIt) 1.4.9 (MIT, see [LICENSE](LICENSE)) with one change:
pressing T on a **collapsed** NEI item group (for example logs) searches for any item in the group. An expanded
group or a single item works as before.

- The search runs on the server, so the server needs this jar too. Replace its `findit-1.4.9.jar` and restart it.
- On a server with the stock jar, T searches only the item shown and says so once in chat. Players with the stock
  jar can join a server that has this one.
- Groups too large for one packet are cut short, with a chat message.

Build with JDK 25: `gradlew.bat build` with `VERSION=1.4.9-group.1` set.

---

The upstream README follows.

# FindIt
##### For those times when you just can't remember where you placed your EV Mixer!

This is inspired by the "Search in nearby inventories" feature from 1.7.10 Extra Utilities, and from 1.12+ [FindMe](https://github.com/Buuz135/FindMe). As well as searching for items and fluids in inventories, FindIt will also search the world for placed tile entities!

Did you forget where you placed your EV Mixer?

Well, no problem now!  Locate the item in NEI, hover over it, and hit 'Y' (the default keybind). If it's within range (+/-16 blocks), an outline will flash around it for you to locate it!

Dependencies:
[NotEnoughItems](https://github.com/GTNewHorizons/NotEnoughItems)
[GTNHLib](https://github.com/GTNewHorizons/GTNHLib)

FindIt has special support for the following mods' containers:
* [AdventureBackpack](https://github.com/GTNewHorizons/AdventureBackpack2): Finds items and fluids inside backpacks when inside another container.
* [Minecraft Backpack Mod](https://github.com/GTNewHorizons/Minecraft-Backpack-Mod/): Finds items inside backpacks when inside another container.
* [Forestry](https://github.com/GTNewHorizons/ForestryMC): Finds items inside backpacks when inside another container.
* [ProjectRedExploration](https://github.com/GTNewHorizons/ProjectRed): Finds items inside backpacks when inside another container.
* [Draconic Evolution](https://github.com/GTNewHorizons/Draconic-Evolution/): Finds placed items.
* [Thaumcraft 4](https://www.curseforge.com/minecraft/mc-mods/thaumcraft/files/2227552): Finds essentia in placed containers.
  * [Aspect Recipe Index](https://github.com/GTNewHorizons/AspectRecipeIndex): Also finds essentia when trying to "find" its aspect items. 
  * [Thaumcraft NEI Plugin](https://www.curseforge.com/minecraft/mc-mods/thaumcraft-nei-plugin) Also finds essentia when trying to "find" its aspect items.