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

`python tools/countries.py check` tests the index. The format of the packs stands at the top of `tools/countries.py`.

## Something is wrong in my country

- **A sign says the wrong thing, a lane is missing**: the data is OpenStreetMap. Correct it there (`destination`, `turn:lanes`, `junction:ref`), and it is right for everybody with the next pack.
- **The colours of the signs or the word over the exit**: `LOOKS` in `tools/countries.py`.
- **Traffic on the wrong side**: `LEFT` in the same file.

Then run `index` and open a pull request with the new `catalog/countries/index.json`.

## Fair use

OpenFreeMap, BRouter, Photon and Open-Meteo are free services that somebody else pays for. Anima fetches each file once, keeps what it has seen, and limits the size of an offline area (24 000 tiles). A fork with many users should run its own servers.
