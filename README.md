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
- **Through portals.** Together with [Drive-Through Portals](https://github.com/R41R41/DriveThroughPortals) a course can go through a portal, even into the Nether and back.

## Requirements

| Minecraft | Fabric Loader | Fabric API | Java |
| --- | --- | --- | --- |
| 1.21.11 | 0.20.1 or newer | yes | 21 |
| 26.4 / 26.4.1 | 0.20.1 or newer | yes | 25 |

Download the jar for your Minecraft version from [Releases](https://github.com/R41R41/RaceLine/releases) and put it in the `mods` folder.
Install it on the server and on every client. For single player, the client is enough. Drive-Through Portals is optional.

Building courses and opening races needs permission level 2 (cheats on, or operator). Joining a race does not.

## Just try it

```
/raceline track demo mycourse
/raceline race create mycourse 3
/raceline race addbot 3
/raceline race start
```

The first line builds a demo course from where you stand, so use an open place. With the portal mod installed,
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
| `/raceline race top <course>` | Fastest laps and races |
| `/raceline race gate ring <course> <radius>` | Place a ring the racers must pass |
| `/raceghost on` / `off`, `/racehud on` / `off` | Show or hide the ghost and the panel, only for you |

Whoever falls off the road and cannot get back is put back near the last gate after about 1.5 seconds, with a new vehicle if the old one is
gone. After the race everybody goes back to where they were if there is no ground under them.

## Files

- Courses are saved in the world, in `raceline/`. `/raceline track export <course>` writes one to `raceline/export/`, and
  `/raceline track import <file>` reads it in another world.
- Server settings (countdown, time limit, who may open races, how soon a fallen racer is put back, how good the bots are): `raceline/race/config.json`.

## Known limits

- This is an early version. It has been tried mostly in single player with bots, and little with several people on one server.
- The demo course does not look at the ground: near hills or houses it goes right through them.

## Building the mod

You need JDK 25 to run Gradle, JDK 21 for the 1.21.11 version, and the jars of Drive-Through Portals for both versions (to compile
against, the mod runs without it). Put those into `libs/portal/`, or build that project in a folder next to this one.

```
./gradlew :1.21.11:build :26.4.1:build
```

The jars are in `versions/<Minecraft version>/build/libs/`.

## License

[CC0-1.0](LICENSE)
