# Cameras, parking and the 360 view

Anima can show the car's cameras in three places: beside the car while it reverses, with distances and a picture from above; above the car with the turn signal; and in the dashcam. Each of them can be left to the head unit's own app or switched off, under *Settings → Cameras*.

- [Which cameras can be used](#which-cameras-can-be-used)
- [Choose and turn a camera](#choose-and-turn-a-camera)
- [In reverse gear](#in-reverse-gear)
- [Lay a camera on the road (360)](#lay-a-camera-on-the-road-360)
- [Parking sensors](#parking-sensors)
- [The turn signal picture](#the-turn-signal-picture)
- [In a profile](#in-a-profile)
- [When no camera is offered](#when-no-camera-is-offered)

## Which cameras can be used

Those that Android offers to apps (Camera2). On many head units that is the case for USB cameras and for the inputs of an AHD or CVBS board, on others it is not.

A reversing camera that is wired straight to the display never reaches Android. The head unit goes on showing it itself, over everything, and Anima does not stand in its way. The same holds for the camera app of a factory unit: choose *The head unit's own* under *Parking and 360* and Anima opens that one.

To see what your unit offers:

```
adb shell dumpsys media.camera | grep -E "Camera ID|Device [0-9]+ "
```

## Choose and turn a camera

*Settings → Cameras → Rear camera* (or front, left, right):

| Setting | For |
|---|---|
| Picture source | the number of the camera |
| Part of the picture | many 360 boxes send four cameras in one picture. Choose the quarter or half that belongs to this one |
| Mirror left and right | when they are the wrong way round |
| Rotate | when it stands on its side or on its head |

A rear camera is usually mirrored by its own cable. Hold a hand to the left side of the car: if it is seen at the left of the picture, it is right for a camera that is used like a mirror.

## In reverse gear

The 3D car turns until it is seen from above. Around it lie the 360 picture and the distances, as far as the car has them. The rear camera stands beside it like an app, in its own shape, and the bar between the two can be pulled. The buttons below the picture change to another camera or to the view from above alone.

| The car has | What is seen |
|---|---|
| a rear camera, and 360 or parking sensors | both, side by side |
| only a rear camera | its picture over the whole screen |
| only parking sensors | the car from above, and the map stays |

*Settings → Cameras → Camera picture* puts the picture on a card above the car instead, so that the map stays in any case.

## Lay a camera on the road (360)

For the view from above Anima has to know where the road lies in each picture. It takes four points for each camera and about ten minutes for the whole car.

1. Park on level ground with 2.5 m free on every side.
2. Mark a rectangle on the ground in front of each camera, with chalk, tape or four bottles. It begins **0.4 m** from the car and ends **2.4 m** from it.
   - Front and rear: **2.5 m** wide, half of it on either side of the car's middle.
   - Left and right: **3 m** long, half of it on either side of the car's middle.
3. Open the camera and choose *Calibrate 360*. Pull the four corners onto your marks. *Lens curvature* takes out the bend: move it until lines that are straight on the ground look straight in the preview.
4. Do the same for the other cameras. Their pictures meet at the corners of the car; if a line on the ground has a step there, pull the nearest point a little.

The view works with any number of cameras. With the rear one alone it shows the road behind the car, and where there is no camera there is simply the car on dark ground.

## Parking sensors

Up to 16 distances are drawn around the car: four at the front, four at the rear, and four along each side for cars that have them at the doors. Their signals are `park_front_1` to `park_front_4`, `park_rear_…`, `park_left_…` and `park_right_…`; [SENSORS.md](SENSORS.md) tells how to map them, and [PROFILES.md](PROFILES.md) in what unit they are kept.

Under *Parking and 360* the user decides whether the view opens in reverse gear, whether it opens when something is near while the car creeps, and whether Anima beeps. The beep is off at first: most cars do it themselves.

> The parking view is a help and not a safety system. The pictures and distances can be late, wrong or missing. Look around.

## The turn signal picture

With a left and a right camera chosen, the one on the side of the turn signal appears as long as it blinks. It lies above the car, on the driver's side. On the road the car and the speed go down for it; a parked car stays as large as it is and only moves a little out of the way. The picture keeps the shape of the camera and is never drawn so large that it gets coarse. Making more room for the car does not make it larger, and it stands still while apps beside it open, close or are pulled.

The settings hold from which speed to which, how large, where, mirrored or not, and how far it is enlarged. Instead of above the car it can lie in a corner of the screen: always the same one, or the one on the side of the turn signal. A touch or a swipe closes it.

To have it over other apps that fill the screen, allow *Display over other apps*; the page has a shortcut to it.

## In a profile

A profile can bring the cameras along, so that others with the same car and unit need not set anything:

```json
"cameras": {
  "rear":  {"camera": "0", "mirror": true, "bend": 0.8, "points": [0.21, 0.42, 0.79, 0.42, 0.97, 0.88, 0.03, 0.88]},
  "left":  {"camera": "1", "part": "bottom_left"},
  "right": {"camera": "1", "part": "bottom_right", "turn": 180}
}
```

| Key | Meaning |
|---|---|
| `front`, `rear`, `left`, `right` | where the camera looks |
| `camera` | the number that Android gives it, as text |
| `part` | `whole` (usual), `top_left`, `top_right`, `bottom_left`, `bottom_right`, `left`, `right`, `top`, `bottom` |
| `turn` | 0, 90, 180 or 270 degrees |
| `mirror` | `true` changes left and right |
| `bend` | the lens, from 0 (straight) to 1 (fisheye); 0.8 if it is not given |
| `points` | the four corners of the rectangle in the picture, each x and y from 0 to 1, counted from the upper left. Seen by somebody who looks the way the camera does: far left, far right, near right, near left |

What the user sets in the launcher counts more than the profile. Calibrating by hand and copying the numbers is the easiest way: `adb shell run-as id.anima cat shared_prefs/settings.xml` shows them under `eyes` in a debug build. Points belong to one car with its cameras in their places; leave them out of a profile for the catalog unless all cars of that kind come with the same factory cameras.

## When no camera is offered

- *This head unit offers no cameras to apps*: the unit keeps the picture to itself. Choose its own app under *Parking and 360*.
- The picture is black: another app has the camera open. Many units keep the reversing app running; close it, or restart the unit.
- The picture is green or striped: the input expects another signal (AHD 720p, 1080p, CVBS, PAL or NTSC). That is set in the unit's factory settings, not in Anima.
