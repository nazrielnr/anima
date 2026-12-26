# Performance

Many head units have four slow cores and a graphics chip from 2017; others are as fast as a new phone. Anima draws the same picture on all of them and makes it simpler where that is needed. *Settings → Performance* works like the graphics settings of a game.

| Level | 3D pixels at most | Smooth edges | Pictures a second while driving | Beside the road | Reflections, glass |
|---|---|---|---|---|---|
| Saver | 0.38 million | off | 20 | nothing | off |
| Low | 0.62 million | 2x | 30 | some | on, simple blur |
| Medium | 1.15 million | 4x | 60 | all | on, with lens |
| High | 2.6 million | 4x | 60 | all | on, with lens |

Each part can also be set alone: resolution, edges, frame rate, reflections, hills, roadside, road shape and glass.

**Automatic**, the usual setting:

1. guesses from the names of the graphics chip, the memory and the number of cores,
2. measures once during the opening how long the showroom takes to draw, and remembers it,
3. watches while driving. If even every second picture is late, it goes down one level; after three such drives it stays there,
4. goes down while Android reports that the unit is hot, and back up when it has cooled.

When nothing moves, nothing is drawn: parked, the launcher takes next to no power.

The blur behind the cards uses Android's own effects from Android 13 on, with a thin bent rim. Below that a small blurred copy of the map does the same.

## Helping a slow unit

- Choose *Saver*, or *Medium* with 50 % resolution.
- Close apps that run beside the car; each one draws a picture of its own.
- Turn off the 3D buildings (*Flat map*).

## Measuring

```
adb shell dumpsys gfxinfo id.anima reset
# use it for a while
adb shell dumpsys gfxinfo id.anima | grep -E "Total frames|Janky|percentile"
adb logcat -s Anima | grep -E "graphics|quality"
```

Please send these numbers with the name of your unit when something stutters. If your chip is judged wrongly, `Quality.CHIPS` is the table to correct.
