# A 3D model of your own car

Anima comes with a hatchback, a sedan, an SUV, an MPV, a pickup and a Chevrolet Trax. Any other car can be brought along as a `.glb` file. Doors, boot, bonnet, wheels, glass and lamps then move and light up like those of the built-in ones.

## Bring it in

*Settings → Car → 3D model → Import a 3D model (.glb)*, or open the file in the head unit's file manager and choose Anima. By adb:

```
adb push mycar.glb /sdcard/Android/data/id.anima/files/cars/
```

If it stands the wrong way round, turn it on the same page. If something is missing or does not move, the names are the reason; see below.

## What the file has to be

| | |
|---|---|
| Format | glTF 2.0, binary (`.glb`), with its textures inside |
| Not | Draco or meshopt compression: save it again without |
| Size | 48 MB at most, 12 MB for the [catalog](../catalog/README.md) |
| Triangles | 900 000 at most. Anima draws at most 110 000 and makes heavier models lighter by itself; one that you have simplified by hand looks better |
| Measures | metres. Centimetres, millimetres and inches are recognised by the car's length |
| Animations, bones | are not read; Anima moves the parts itself |

Which end is the front, which door is which and where the hinges are, Anima finds out from the shape. Only what a part *is* has to stand in its name.

## Names

The name of the object, of a group above it, or of its material has to contain one of these words. Capitals do not matter.

| Part | Words |
|---|---|
| Doors | `door`, `pintu`; with `front` or `rear` if they are not clearly before or behind the middle |
| Boot | `trunk`, `tailgate`, `liftgate`, `boot_lid`, `rear_hatch`, `bagasi` |
| Bonnet | `hood`, `bonnet`, `kap_mesin` |
| Wheels | `wheel`, `tyre`, `tire`, `rim_`, `velg`, `roda`. All four may be one object |
| Glass | `glass`, `window`, `windshield`, `kaca`, or a transparent material |
| Head lights | `headlight`, `head_light`, `headlamp`, `low_beam`, `high_beam`, `drl`, `lampu_depan` |
| Tail lights | `taillight`, `tail_light`, `brake_light`, `stop_light`, `rear_light`, `lampu_belakang` |
| Turn signals | `turn_light`, `turn_signal`, `indicator`, `blinker`, `sein` |
| Inside | `interior`, `seat`, `dashboard`, `steering`, `cabin`, `jok`, `kursi` |
| Paint (a material) | `paint`, `cat_mobil`. Without it, the material that covers most of the body is painted |

Everything else is body. A floor or backdrop (`ground`, `shadow`, `studio`, a flat `plane`) is left out.

A door needs its own object, cut out of the body, with its glass and inner side as children, so that they move along.

## In Blender

1. Join and separate until each moving part is one object, and name it as above.
2. *Object → Apply → All transforms*. Put the car on the ground.
3. *Mesh → Clean up → Decimate* if it has more than about 100 000 triangles. Keep the body, take away under the car and inside the engine bay.
4. *File → Export → glTF 2.0*: format **glTF Binary**, *Apply modifiers* on, *Compression* off, *Animation* off.

To begin with something that already fits, let Anima's own generator write one of its cars and pull it into shape:

```
pip install numpy scipy scikit-image
python tools/model/generic.py suv --glb      # build/model/suv.glb
```

## Where models come from

Only bring into the catalog what you may hand on. A model out of a game, from a car maker's website, or bought with a licence for personal use is not. Your own work, CC0 and CC-BY are; with CC-BY, the author's name goes into `modelLicence`. For your own head unit, use what you like.
