# RaceLine

[日本語](README.ja.md)

Draw a race course in the air with a wand, then race on it. Loops, spirals, walls: the road is a smooth surface, not blocks,
and your boat sticks to it.

![A course with a loop and a spiral](docs/images/course.png)

- **Build by pointing.** Place points and the road appears between them, or put down ready-made parts: curves, banks, loops,
  spirals, jumps, wall rides.
- **Try it at once.** One key puts you on the course, the same key brings you back to editing. A check marks in red the places
  where a boat would fall off.
- **Race.** Countdown, laps, places, best times, a ghost of your best lap, and bots that fill the grid.
- **By boat, on a horse or on foot.**
- **Hoops in the air.** Fly through them with an elytra, or with anything else: for the best time, or for points.
- **Through portals.** Together with [Drive-Through Portals](https://github.com/R41R41/DriveThroughPortals) a course can go through a portal, even into the Nether and back.

## Requirements

| Minecraft | Fabric Loader | Fabric API | Java |
| --- | --- | --- | --- |
| 1.21.11 | 0.20.1 or newer | yes | 21 |
| 26.4 / 26.4.1 | 0.20.1 or newer | yes | 25 |

Download the jar for your Minecraft version from [Releases](https://github.com/R41R41/RaceLine/releases) and put it in the `mods` folder.
Install it on the server and on every client. For single player, the client is enough. Drive-Through Portals is optional.

Building courses and opening races needs permission level 2 (cheats on, or operator). Joining a race does not.
To turn cheats on in a world you already have:

- **26.4.1**: Esc → *World Options...* → *Allow Cheats: ON* → *Apply Changes*
- **1.21.11**: Esc → *Open to LAN* → *Allow Cheats: ON* → *Start LAN World* (lasts until you close the world)
- **On a server**: an operator gives it to you with `/op <name>`

## Just try it

Hold the **Course Wand** (*Tools & Utilities* in the creative menu, or `/raceline editor wand`), press `R` and choose
*Put a sample course here*. `B` puts you in a boat on it, `B` again brings you back.

For a race against bots:

```
/raceline track demo mycourse
/raceline race create mycourse 3
/raceline race addbot 3
/raceline race start
```

The first line builds the same sample course from where you stand. Near hills, trees and houses it is put as high as it has to be to
stay clear of them (`/raceline track demo mycourse here` builds it right at your feet instead). With the portal mod installed,
`/raceline track demo portal mycourse` builds one that goes through portals.

## Building a course

Get the **Course Wand** with `/raceline editor wand` or from *Tools & Utilities* in the creative menu. Hold it, and:

| Key | What it does |
| --- | --- |
| Right-click | Place the next point (wheel: distance) |
| Left-click | Choose a point. Hold and move to drag it |
| `R` | Palette: parts, surface, width, side walls, save, check |
| `,` / `.` | Choose a part directly. Right-click places it, wheel changes its size |
| `G` | Grab the chosen point (Shift: up and down only, Ctrl: grid) |
| `J` / `K` | Bank left / right |
| `V` / `Delete` | Insert a point / remove the chosen one |
| `O` | Close the course into a lap, or open it |
| `B` | Try the course, and back to editing |
| `M` | Record the line you ride as a new road |
| `U` | Connect the end of the road to a portal nearby |
| `Ctrl+Z` / `Ctrl+Y` | Undo / redo |
| `N` / `H` | New course / save |
| `F6` | Help on the screen |

All keys can be changed in the controls menu.

**Surfaces.** *Ice* and *blue ice* slide like the vanilla blocks, so curves need a lot of room or a side wall. *Normal* grips.
*Boost* pushes you forward. *Magnet* holds you on walls and ceilings.

## Racing

| Command | What it does |
| --- | --- |
| `/raceline race create <course> [laps]` | Open a room (2 laps if you leave it out) |
| `/raceline race join [room]` / `leave` | Join or leave |
| `/raceline race ready` | Say that you are ready |
| `/raceline race back` | During a race: put me back at the last gate (when you are stuck) |
| `/raceline race start` / `cancel` | Start or call off (the one who opened the room) |
| `/raceline race vehicle <boat, horse, walk, free>` | What the room races with (`free`: whatever you sit in comes along to the grid) |
| `/raceline race addbot [count]` | Add bots (1 to 16) |
| `/raceline race top <course>` | Fastest laps and races, per vehicle and number of laps (a course with a new shape starts a new table) |
| `/raceline race gate ring <course> <radius>` | Place a ring the racers must pass |
| `/raceghost on` / `off`, `/racehud on` / `off` | Show or hide the ghost and the panel, only for you |

Whoever falls off the road and cannot get back is put back near the last gate after about 1.5 seconds, with a new vehicle if the old one is
gone. After the race everybody goes back to where they were if there is no ground under them.

## Hoops

![Through a row of hoops in the sky with an elytra](docs/images/hoops.png)

Hoops hang in the air and need no road. Whatever you move with counts: an elytra, a boat, a horse, your feet.

```
/raceline hoop demo sky
```

builds a sample where you stand (best from a high place, with an elytra on). Go through the green hoop and the clock runs.
The hoop to go for next has a gold ring and an arrow.

**For time** (the default): the time from the first hoop to the last, also after a countdown, with the difference to your own best at each one. Go through the green hoop
again to start over. **For points:** 60 seconds, each hoop is worth 10 to 100 (the rainbow ones), the small ring in its middle counts double, and all hoops come back once every
one of them was passed. Hoops can be passed in any order, or only by number if you set it so. A teleport does not go through hoops, a portal
of Drive-Through Portals does: a course can go on behind it.

Get the **Hoop Wand** with `/raceline hoop wand` or from *Tools & Utilities*. Everything is saved at once.

| Key | What it does |
| --- | --- |
| Right-click | Place a hoop where you look (on the ground it stands upright). The first one is the start |
| Left-click | Choose a hoop by its rim or its middle. Hold and move to carry it |
| Wheel / Shift + wheel | Distance / size |
| `J` / `K` | Turn it left / right, with Shift: tilt it |
| `,` / `.` | Points: 10, 20, 30, 50, 100 |
| `R` | Settings: time or points, order, time limit, name |
| `B` | Try the course, and stop |
| `Delete`, `Ctrl+Z` / `Ctrl+Y`, `N` | Remove the chosen hoop, undo / redo, new course |

| Command | What it does |
| --- | --- |
| `/raceline hoop start <course> [players]` | Start after a countdown. Several players start together and get a list of places at the end, by the time from the start signal |
| `/raceline hoop quit` | Stop |
| `/raceline hoop top <course>` | The best ten. Moving a hoop or changing the rules begins a new list |
| `/raceline hoop list` | All hoop courses |
| `/raceline hoop add <course> <radius> [points]` | A hoop where you stand, facing the way you look |
| `/raceline hoop mode / order / seconds / rename / remove / delete` | Change a course without the wand |

Changing courses and starting other players needs permission level 2, playing does not.

## Files

- Courses are saved in the world, in `raceline/`. `/raceline track export <course>` writes one to `raceline/export/`, and
  `/raceline track import <file>` reads it in another world.
- Hoop courses and their best lists are in `raceline/hoops/` of the world.
- Server settings (countdown, time limit, who may open races, how soon a fallen racer is put back, how good the bots are): `raceline/race/config.json`.

## Known limits

- This is an early version. It has been tried mostly in single player with bots, and little with several people on one server.
- In the Nether, the sample courses do not look at the ground: they go right through it.

## Building the mod

You need JDK 25 to run Gradle, JDK 21 for the 1.21.11 version, and the jars of Drive-Through Portals for both versions (to compile
against, the mod runs without it). Put those into `libs/portal/`, or build that project in a folder next to this one.

```
./gradlew :1.21.11:build :26.4.1:build
```

The jars are in `versions/<Minecraft version>/build/libs/`.

## License

[CC0-1.0](LICENSE)
