# Dashcam

Anima has a dashcam view of its own: live picture beside the car, films of one minute, incidents, and a player. Another app can take its place, or none, under *Settings → Cameras → Dashcam*.

## Which dashcams work

The built-in view speaks to the USB dashcams that are sold for head units with the app **F-Vision** (USB 1902:3241 and its relatives). If yours is another one, choose its app; it then opens beside the car like any other.

## Films

- One minute each, H.264, 1280x720, about 2 GB an hour, in the folder `Dashcam` of the unit or of a USB stick. The place is chosen in the list of films.
- At most 32 GB in the unit, with 5 GB left free; a stick is filled up to 0.5 GB. The oldest go first.
- Films are safe against a sudden loss of power: at most the last two seconds are lost.
- There is no sound: the dashcam sends pictures only.

## Incidents

An incident keeps the films from 20 seconds before to 20 seconds after it.

| Kind | When |
|---|---|
| Hard braking | 3.6 m/s² for one second, from 15 km/h on |
| Impact | the car's speed falls by 11 m/s² within half a second, or the unit's motion sensor feels 1.5 g along the car or 2.5 g in any direction while driving |
| Sharp swerve | 4 m/s² sideways, worked out from steering angle and speed, from 25 km/h on |
| Marked | the flag was touched |

The limits lie well above ordinary driving, but only a few drives have been compared. An impact has never been measured for real. `Shocks.java` holds the numbers.

## How the camera sends its picture

For whoever wants to support a relative of it. The dashcam passes for a USB stick of 2 GB. A file `VSFILE` (196 608 bytes) always holds the newest picture. It has to be read with `O_DIRECT`; otherwise the kernel gives back an old one. Anima never writes to it.

| Place | Meaning (little endian) |
|---|---|
| 0x00, 2 bytes | state: 0x4000 records, 0x0200 memory card there, 0x8000 plays a film |
| 0x0C, 4 bytes | size of the JPEG |
| 0x10, 4 bytes | number of the picture, one more each time |
| 0x2C, 4 bytes | the same as the word at (size − 8) / 4 · 4 in the JPEG; if not, the next picture has already been written over it |
| 0x2200 | the JPEG, 1280x720 |

About 19 pictures arrive each second. The classes are `DashFrame` (what the file means), `DashcamService` (reads and records, in a process of its own because Android kills whoever has a file open on a stick that is pulled out), `Recorder` and `Mp4`, `Shelf` and `Reel` (films), `DashView` and `DashPainter` (what is seen).
