# Countries

The map and its 3D buildings cover the whole world from the first start. What differs from country to country can be downloaded, so that finding a way, the shape of the 3D road and the signs over it work without a network. *Settings → Country* shows every part with its size before anything is fetched.

| Part | What it is for | Size | From |
|---|---|---|---|
| Roads | finding a way without a network; lanes, ramps, flyovers, underpasses and tunnels of the 3D road | half of all countries below 60 MB; Indonesia 250 MB, Germany 890 MB, the USA 1.8 GB | [BRouter](https://brouter.de/brouter/segments4/) |
| Signs | what stands on the signs ("left Jakarta, right Bandung"), exit numbers, arrows on lanes | a few MB | this project's release `countries` |
| Toll roads | toll gates, the order of the exits, kilometre posts | less than 2 MB | this project's release `countries` |
| Map area | the map with its buildings for a place without a network, for example a city | shown while choosing | OpenFreeMap |

Road data comes in squares of five degrees. Neighbouring countries share them, so the second country is often smaller than its number says.

The chosen country also decides which side of the road is used, the colours of the signs and the word over an exit. *Automatic* takes the country of the mobile network, or else that of the unit's language. Indonesia's signs and toll roads come with the app; those of other countries are there once the release `countries` has been made.

## The road signs of a country

How far before an exit its signs stand, what they count in, how a warning and a kilometre post look, and the names on the pictures in the settings are not in the code. They are in [`catalog/countries/roadsigns.json`](../catalog/countries/roadsigns.json), which is edited by hand:

```json
"jp": {"source": "NEXCO East, 2016", "warning": "diamond", "post": "wide",
       "boards": {"motorway": [2000, 1000, 500]},
       "places": ["御殿場", "静岡", "名古屋", "東京料金所"]}
```

What a country does not say is taken from `default`.

| Key | What it is | Values |
|---|---|---|
| `source` | where the distances are from; for the reader only | text |
| `units` | what the signs count in | `metric`, `miles`, `miles-yards` |
| `milestones` | what the kilometre posts count, used when the pack is made | `km`, `mi` |
| `exits` | whether the number of an exit is its kilometre (then posts are worked out from it) or exits are just counted; used when the pack is made | `distance`, `counted` |
| `warning` | the sign that warns | `diamond`, `triangle`, `yellow-triangle`, `black-triangle` |
| `post` | the kilometre post | `home`, `white`, `green`, `blue`, `wide`, `british`, `indian`, `mile` |
| `boards` | how far before an exit the signs stand, for each kind of road | see below |
| `places` | an exit, two places straight ahead, a toll gate | four texts |

`boards` names the kinds of road `motorway`, `primary` (also trunk), `secondary` (also tertiary), `local`, and `road` for every kind that is not named. A distance is a number of metres, or a text with `m`, `km`, `mi`, `ft` or `yd`, such as `"0.5mi"`. A country may have any number of them. The launcher looks as far ahead as the farthest one needs, so a very long one costs time on the head unit.

The list of countries in the settings begins with those that are fully supported: a sign pack and a toll pack in `index.json`, and `places` here. All others follow under *Data belum lengkap*. A country moves up by itself once it has all three.

A new country needs only a new entry. A new shape of a sign or a post, or another kind of road, needs code (`SignPainter`, `Country`).

Change `updated` to the day of the change: the launcher takes the newer of the file that came with it and the one it has fetched from the release `countries`. The workflow below puts the file there.

## How the packs are made

`.github/workflows/countries.yml` makes the sign and toll packs from the OpenStreetMap extracts of [Geofabrik](https://download.geofabrik.de) and puts them into the release `countries`, together with the index. It runs once a month for the countries that are listed in it, and by hand for any other:

*Actions → countries → Run workflow →* `de fr nl`

On a computer:

```
osmium tags-filter -o de.osm germany-latest.osm.pbf w/highway=motorway w/turn:lanes,turn:lanes:forward,turn:lanes:backward \
  w/destination,destination:ref,destination:forward,destination:backward n/highway=motorway_junction,milestone n/barrier=toll_booth
python tools/countries.py signs de --osm de.osm
python tools/countries.py index
```

Few kilometre posts are mapped in some countries, and where exits are only counted their numbers do not help. For Japan and Malaysia `tools/kilometres.json` says at which kilometre each exit lies, taken from the tables of Wikipedia (CC BY-SA 4.0). Posts are only put up where these numbers agree with the length of the road. `python tools/countries.py kilometres jp --osm jp.osm` fetches them anew and keeps what is written by hand: `off`, roads whose posts count on from another road and so differ from the table, by how their names begin; and `start`, what the posts of a road say where its table says 0.

`python tools/countries.py check` tests the index. The format of the packs stands at the top of `tools/countries.py`.

## Something is wrong in my country

- **A sign says the wrong thing, a lane is missing**: the data is OpenStreetMap. Correct it there (`destination`, `turn:lanes`, `junction:ref`), and it is right for everybody with the next pack.
- **The colours of the signs or the word over the exit**: `LOOKS` in `tools/countries.py`.
- **Traffic on the wrong side**: `LEFT` in the same file.
- **The distance of the signs before an exit, the warning, the kilometre post**: `catalog/countries/roadsigns.json`, see above.

Then run `index` and open a pull request with the new `catalog/countries/index.json`.

## Fair use

OpenFreeMap, BRouter, Photon and Open-Meteo are free services that somebody else pays for. Anima fetches each file once, keeps what it has seen, and limits the size of an offline area (24 000 tiles). A fork with many users should run its own servers.
