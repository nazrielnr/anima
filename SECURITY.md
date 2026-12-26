# Security

## Report something

Please do not open a public issue. Use [a private report](../../security/advisories/new) and say what is possible, on which version, and how it can be seen. You get an answer within two weeks, and are named in the release if you like.

Only the newest release gets fixes.

## What counts

Anima runs in a car and is trusted with much on the head unit. We take these most seriously:

- another app or somebody in the same network gets at what Anima may do: the helper that shows apps inside the launcher (`Helper`, `Door`, `Butler`, `Valet`), its ADB key, the source that listens to the network
- something from outside is run or overwrites files: profiles, 3D models, cars of the catalog, country packs, answers of the services
- places, routes, films or signals of the car leave the unit without having been asked for
- anything that makes Anima write to the car. It must never do that

## Good to know

- Anima only listens to the car. The one exception that reaches the head unit, not the CAN bus, are the climate buttons; they are off until the user allows them.
- Leave ADB over the network on only in a network that is yours. It gives whoever is in it full access to the unit, with or without Anima.
- A profile is data, not code. It can make Anima show wrong numbers, though: choose cars from the catalog that are marked as proven, and compare them with the instruments.
