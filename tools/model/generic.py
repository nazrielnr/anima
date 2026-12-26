"""Makes app/src/main/assets/cars/{hatchback,sedan,suv,mpv,pickup}.bin: cars of no maker, for every car that has no model of its own.

    python tools/model/generic.py              all of them
    python tools/model/generic.py suv --view   one, and a picture of it in build/model
    python tools/model/generic.py suv --glb    one as build/model/suv.glb: to be opened in Blender as a start for a car of your own, see docs/MODELS.md

Needs numpy, scipy and scikit-image. A body is the place where a sum of soft limits is zero: the side view, the nose, the tail and the cabin
each cut away what lies outside of them. Its skin is then cut along the lines of doors, glass and lamps. The measures of each kind are in KINDS."""
import os
import struct
import sys
import time

import numpy as np

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import mesh
import shapes

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..')
OUT = os.path.join(ROOT, 'app', 'src', 'main', 'assets', 'cars')
WINDOW, SOLID, LAMP = 0, 1, 2

# colour, how much of it is the paint the user chooses, gloss, lights up with its lamp, metal
PAINT = ((.80, .80, .80), 1, 1, 0, 0)
BLACK = ((.115, .12, .13), 0, .16, 0, 0)
GAP = ((.02, .02, .024), 0, 0, 0, 0)
PIANO = ((.035, .037, .042), 0, .9, 0, 0)
CHROME = ((.62, .64, .67), 0, 1, 0, 1)
SILVER = ((.60, .62, .64), 0, .5, 0, .25)
GLASS = ((.05, .06, .07), 0, 1, 0, 0)
CABIN = ((.115, .118, .125), 0, .10, 0, 0)
CLOTH = ((.17, .172, .18), 0, .04, 0, 0)
RUBBER = ((.052, .054, .058), 0, .10, 0, 0)
DARK = ((.028, .03, .034), 0, .35, 0, 0)
LENS = ((.42, .46, .52), 0, 1, 1, .45)
BRIGHT = ((.72, .75, .80), 0, 1, 1, .2)
RED = ((.40, .03, .04), 0, 1, 1, 0)
AMBER = ((.62, .56, .50), 0, 1, 1, 0)

# Metres. front, base, rear: from the nose to the front axle, between the axles, to the tail. hood: how high it is at the nose and at the screen; cowl: the foot of the
# screen, behind the front axle; screen: how far it leans; belt: the lower edge of the windows at the front and at the back; roof: how far it falls to the back;
# back: the foot of the rear window, ahead of the tail, and how far that leans; deck: the height of the boot lid; post: the middle post, behind the middle.
KINDS = dict(
    hatchback=dict(front=.80, base=2.55, rear=.70, wide=1.745, high=1.50, wheel=.312, floor=.17, hood=(.80, .985), cowl=.30, screen=.78, belt=(.965, 1.045), roof=.075, back=(.20, .36), post=.02, quarter=0),
    sedan=dict(front=.86, base=2.72, rear=1.06, wide=1.82, high=1.455, wheel=.330, floor=.16, hood=(.77, .965), cowl=.36, screen=.88, belt=(.945, 1.00), roof=.10, back=(.50, .72), deck=1.045, post=.02, quarter=0),
    suv=dict(front=.88, base=2.69, rear=.95, wide=1.875, high=1.69, wheel=.362, floor=.225, hood=(.96, 1.115), cowl=.32, screen=.72, belt=(1.085, 1.155), roof=.07, back=(.17, .30), post=.03, quarter=.42, clad=.062, rails=1),
    mpv=dict(front=.80, base=2.78, rear=.86, wide=1.765, high=1.70, wheel=.322, floor=.19, hood=(.86, 1.045), cowl=.16, screen=.86, belt=(1.005, 1.055), roof=.05, back=(.09, .20), post=.10, quarter=.55, rows=3),
    pickup=dict(front=.92, base=3.09, rear=1.24, wide=1.885, high=1.80, wheel=.385, floor=.285, hood=(1.01, 1.165), cowl=.40, screen=.70, belt=(1.135, 1.17), roof=.03, back=(1.56, .10), post=-.16, quarter=0, clad=.066, bed=1),
)


def smax(a, b, r):
    h = np.maximum(r - np.abs(a - b), 0) / r
    return np.maximum(a, b) + h * h * r / 4


def smin(a, b, r): return -smax(-a, -b, r)


def step(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def curve(pts):
    from scipy.interpolate import PchipInterpolator
    p = np.array(sorted(pts)); g = PchipInterpolator(p[:, 0], p[:, 1], extrapolate=False); lo, hi = p[0], p[-1]
    a, b = (p[1, 1] - p[0, 1]) / (p[1, 0] - p[0, 0]), (p[-1, 1] - p[-2, 1]) / (p[-1, 0] - p[-2, 0])
    return lambda x: np.where(x < lo[0], lo[1] + (x - lo[0]) * a, np.where(x > hi[0], hi[1] + (x - hi[0]) * b, g(np.clip(x, lo[0], hi[0]))))


class Body:
    """The outer shape of one kind."""

    def __init__(self, k):
        self.k = k; g = lambda n, o=0: k.get(n, o)
        self.long = k['front'] + k['base'] + k['rear']; e = self.end = self.long / 2; self.half = k['wide'] / 2; H = k['high']
        self.xf, self.xr = e - k['front'], -e + k['rear']; self.wheel = k['wheel']; self.arch = k['wheel'] + .052
        hn, hc = k['hood']; b0, b1 = k['belt']; low = k['floor']; self.low = low
        self.cowl = xc = self.xf - k['cowl']; self.lamp = hn - .105
        rake = k['screen']; self.head = xc - rake  # where the roof begins
        foot, lean = k['back']; self.foot = xb = -e + foot; self.top = xb + lean
        self.bed = bool(g('bed')); self.deck_high = g('deck', None)
        self.nose = curve([(low - .02, e - .16), (low + .10, e - .075), (low + .22, e - .022), ((low + .30 + hn - .22) / 2, e - .002), (hn - .20, e - .012), (hn - .11, e - .045), (hn - .03, e - .115), (hn + .03, e - .21), (hn + .10, e - .40)])
        t = b1 + .02 if not self.deck_high else self.deck_high
        if self.bed: t = b1 + .01
        self.tail = curve([(low - .02, e - .20), (low + .10, e - .09), (low + .20, e - .028), (low + .32, e - .002), (low + .42, e - .012), (t - .22, e - .035), (t - .06, e - .055), (t + .06, e - .085), (t + .2, e - .12)])
        line = [(e, hn - .07), (e - .16, hn - .012), (e - .34, hn + .035), (xc + .30, hc - .045), (xc + .02, hc - .008)]
        line += [(xc - .35, b0 + .010), (xc - .9, b0 + (b1 - b0) * .32), (xb + .6, b1 - .012)]
        if self.deck_high: line += [(xb + .02, self.deck_high - .012), (-e + .22, self.deck_high), (-e, self.deck_high - .012)]
        else: line += [(-e, b1 + .01)]
        self.deck = curve(line)
        self.belt = curve([(xc, b0), (xc - .9, b0 + (b1 - b0) * .30), (xb, b1), (-e, b1 + .01)])
        base = hc - .02
        self.wind = curve([(base - .12, xc + .13), (base, xc + .015), (base + (H - base) * .35, xc - rake * .30), (base + (H - base) * .70, xc - rake * .64), (H - .06, xc - rake * .93), (H + .02, xc - rake * 1.12)])
        lowb = (self.deck_high or b1) - .02; self.back = curve([(lowb - .15, -xb + lean * .10), (lowb, -xb), (lowb + (H - lowb) * .5, -(xb + lean * .42)), (H - .10, -(xb + lean * .84)), (H + .03, -(xb + lean * 1.18))])
        fall = k['roof']; mid = (self.head + self.top) / 2
        self.roof = curve([(self.head + .25, H - .085), (self.head, H - .042), (self.head - .35, H - .008), (mid + (.25 if self.deck_high else 0), H), (self.top + .45, H - fall * (.28 if self.deck_high else .42)), (self.top, H - fall), (self.top - .3, H - fall * 1.9 - .02)])
        w = self.half; self.side = curve([(low - .02, w - .085), (low + .08, w - .030), (low + .24, w - .006), ((low + b0) / 2 + .10, w), (b0 - .16, w - .012), (b0 - .03, w - .040), (b0 + .08, w - .085)])
        self.pane = curve([(b0 - .04, w - .052), (b0 + .06, w - .092), (b0 + (H - b0) * .45, w - .170), (H - .16, w - .262), (H - .06, w - .335), (H + .04, w - .45)])

    def lower(self, x, y, z):
        w, e = self.half, self.end; near = lambda c: np.hypot(x - c, y - self.wheel)
        flare = .024 * (np.exp(-((near(self.xf) - self.arch) / .11) ** 2) + np.exp(-((near(self.xr) - self.arch) / .11) ** 2)) * step(-.1, .1, y - self.low)
        fold = self.belt(x) - .175; crease = .011 * (step(-.035, .015, y - fold) - 1) * step(self.xr - .5, self.xr, x) * step(self.xf + .5, self.xf - .1, x)  # the light catches on it
        hollow = -.012 * np.exp(-((y - self.low - .235) / .10) ** 2) * step(self.xr + .30, self.xr + .7, x) * step(self.xf - .30, self.xf - .7, x)
        side = z - (self.side(y) + flare + crease + hollow - .040 * step(e - .75, e, x) - .045 * step(-e + .8, -e, x))
        front = x - (self.nose(y) - .33 * (z / .8) ** 2.5)
        rear = -x - (self.tail(y) - .185 * (z / .8) ** 2.1)
        fall = np.where(x > self.cowl - .2, .070 * (z / .7) ** 2.4 + .010 * step(-.03, .04, z - np.interp(x, [self.cowl, e - .1], [.60, .46])), .02 * (z / .7) ** 2)
        top = y - (self.deck(x) - fall)
        d = smax(smax(side, front, .16), rear, .11)
        d = smax(d, top, np.interp(x, [self.cowl - .2, self.cowl + .3, e], [.06, .11, .10]))
        lift = np.interp(x, [-e, self.xr, self.xf, e], [.085, 0, 0, .05])
        d = smax(d, self.low + lift - y, .06)
        if self.bed:  # the open box behind the cabin
            box = np.maximum(np.maximum(np.maximum(x - (self.foot - .12), -e + .125 + .185 * (z / .8) ** 2.1 - x), z - (w - .125)), self.belt(x) - .47 - y)
            d = smax(d, -box, .025)
        return d

    def cabin(self, x, y, z):
        e = self.end
        side = z - (self.pane(y) - .055 * step(self.foot + .7, self.foot, x) * (0 if self.bed else 1) - .05 * step(self.head, self.cowl, x))
        front = (x - (self.wind(y) - .17 * (z / .7) ** 2.2)) * .62
        rear = (-x - (self.back(y) - (.06 if self.bed else .20) * (z / .72) ** 2.6)) * .80
        top = y - (self.roof(x) - .046 * (z / .6) ** 2.4)
        d = smax(smax(side, top, .13), front, .075)
        return np.maximum(smax(d, rear, .09), self.k['belt'][0] - .14 - y)

    def f(self, p):
        x, y, z = p[..., 0], p[..., 1], np.abs(p[..., 2])
        d = smin(self.lower(x, y, z), self.cabin(x, y, z), .030)
        if not self.bed and not self.deck_high:  # a lip over the rear window
            r = self.roof(x) - .046 * (z / .6) ** 2.4; t = self.top; back = -x - (-t + .085 - .11 * (z / .6) ** 3)
            lip = smax(smax(smax(y - r + .004, r - .052 - y, .02), back, .03), z - (self.half - .33), .05)
            d = smin(d, np.maximum(lip, x - t - .28), .025)
        return d

    def slope(self, p, e=2e-3): return np.stack([(self.f(p + d) - self.f(p - d)) / (2 * e) for d in np.eye(3) * e], -1)

    def normal(self, p):
        g = self.slope(p); return g / np.maximum(np.linalg.norm(g, axis=-1, keepdims=True), 1e-9)

    def onto(self, p, n=4):
        """Moves points onto the skin; those of the middle plane stay in it."""
        c = p[:, 2] == 0; p = p.copy()
        for _ in range(n):
            g = self.slope(p); p -= np.clip(self.f(p) / np.maximum((g * g).sum(-1), .05), -.03, .03)[..., None] * g
        p[c, 2] = 0
        return p

    def shell(self, cell):
        """The right half as triangles."""
        from skimage.measure import marching_cubes
        lo, hi = np.array([-self.end - .06, self.low - .06, -cell * 1.5]), np.array([self.end + .06, self.k['high'] + .08, self.half + .08]); n = np.ceil((hi - lo) / cell).astype(int)
        g = np.stack(np.meshgrid(*[lo[i] + cell * np.arange(n[i]) for i in range(3)], indexing='ij'), -1)
        v, t, _, _ = marching_cubes(self.f(g), 0, spacing=(cell,) * 3)
        v = self.onto(v + lo)
        v, t = mesh.cut(v, t, lambda p: -p[:, 2], lambda p: p); t = t[v[t][..., 2].mean(1) > 0]; v, t = mesh.compact(v, t); v[np.abs(v[:, 2]) < 1e-3, 2] = 0
        return v, t


def limits(b):
    """What lies where on the skin: for each region a value that is below zero inside of it."""
    k = b.k; e, w = b.end, b.half; X, Y, Z = (lambda p: p[:, 0]), (lambda p: p[:, 1]), (lambda p: p[:, 2]); post = -k['post'] + (b.head + b.cowl) / 2 - .62 if False else (b.xf + b.xr) / 2 - k['post']
    all_ = lambda *g, r=.03: __import__('functools').reduce(lambda a, c: smax(a, c, r), g)
    def where(ok, g):
        def h(p):
            d = np.full(len(p), .5); m = np.flatnonzero(ok(p))
            if len(m): d[m] = np.minimum(g(p[m]), .5)
            return d
        return h
    side = lambda p: (Z(p) > .36) & (X(p) < e - .35) & (X(p) > -e + .10)
    ahead, behind = (lambda p: X(p) > b.xf + .12), (lambda p: X(p) < b.xr + (.75 if b.deck_high else .45))
    roof = lambda p: b.roof(X(p)) - .046 * (np.minimum(Z(p), .62) / .6) ** 2.4
    pillar = lambda p, off: b.wind(Y(p)) - .135 - off  # the screen's edge as seen from the side
    tail = lambda p, off: -b.back(Y(p)) + (.05 if b.bed else .16) + off
    open_top = lambda p: Y(p) - (roof(p) - .070)
    dlo = lambda p: all_(Y(p) - (roof(p) - .078), b.belt(X(p)) + .018 - Y(p), X(p) - pillar(p, .055), tail(p, .045 if b.bed else .075) - X(p), r=.045)
    arch = lambda c, more=0: (lambda p: np.hypot(X(p) - c, Y(p) - b.wheel) - b.arch - more)
    q = k['quarter']; rear_edge = (b.xr + .13 if not q else b.xr + .16)  # where the rear door ends above the wheel
    if b.bed: rear_edge = b.foot + .075
    sill = b.low + (.155 if 'clad' in k else .115)
    front_door = lambda p: all_(X(p) - np.where(Y(p) > b.belt(X(p)), np.minimum(pillar(p, .012), b.xf - b.arch - .085), b.xf - b.arch - .085), post - X(p), sill - Y(p), open_top(p), r=.05)
    rear_door = lambda p: all_(X(p) - post, rear_edge - X(p), sill - Y(p), open_top(p), -arch(b.xr, .050)(p), r=.05)
    wrap = lambda p: Z(p) + .62 * np.maximum(e - .13 - X(p), 0)
    lamp_line = lambda p: b.lamp + .11 * (wrap(p) - .62)
    z0 = .44; fat = .048 if 'clad' not in k else .043
    lamp = lambda p: all_(np.abs(Y(p) - lamp_line(p)) - fat - .03 * (wrap(p) - .62), z0 + .35 * (lamp_line(p) + .05 - Y(p)) - wrap(p), wrap(p) - (.985 if e > 2.2 else .955), r=.022)
    tall = .085 if 'clad' not in k else .135
    grille = lambda p: all_(Y(p) - (b.lamp + .030), b.lamp - tall - Y(p), Z(p) - (z0 - .035 - .30 * np.maximum(b.lamp - Y(p), 0)), r=.03)
    mouth = lambda p: all_(Y(p) - (b.low + .275), b.low + .085 - Y(p), Z(p) - (.40 + .75 * (b.low + .275 - Y(p))), r=.04)
    vent = lambda p: all_(np.abs(Z(p) - .665 - .1 * (Y(p) - b.low - .2)) - .020, np.abs(Y(p) - b.low - .235) - .075, r=.02)
    tl = b.tail_line = (b.deck_high - .155 if b.deck_high else k['belt'][1] - (.215 if b.bed else .075)); sw = lambda p: Z(p) + .55 * np.maximum(X(p) + e - .13, 0)
    if b.bed: tail_lamp = lambda p: all_(np.abs(Y(p) - tl) - .150, .655 - sw(p), sw(p) - 1.02, r=.03)
    elif 'rows' in k: tail_lamp = lambda p: all_(Y(p) - tl - .26, tl - .10 - Y(p), .60 - .25 * np.maximum(tl + .05 - Y(p), 0) - sw(p), sw(p) - .93, r=.03)
    else: tail_lamp = lambda p: all_(np.abs(Y(p) - tl - .05 * (sw(p) - .6)) - .050 - .05 * np.maximum(sw(p) - .6, 0), .455 - sw(p), sw(p) - 1.0, r=.022)
    gw = w - .235
    if b.deck_high: gate = lambda p: all_(Z(p) - gw, X(p) - (b.foot - .035), b.low + .42 - Y(p), r=.05)
    elif b.bed: gate = lambda p: all_(Z(p) - (w - .20), X(p) - (-e + .10 + .185 * (Z(p) / .8) ** 2.1), b.low + .335 - Y(p), r=.03)
    else: gate = lambda p: all_(Z(p) - (gw - .10 * step(k['belt'][1], k['high'], Y(p))), X(p) - (b.top - .012), b.low + .33 - Y(p), r=.06)
    foot = b.deck_high or k['belt'][1]
    window = lambda p: all_(Z(p) - (gw - .045 - .17 * (Y(p) - foot)), foot + .045 - Y(p), (X(p) - (b.top - .06 - .10 * (Z(p) / .6) ** 2)) * .6 if b.deck_high else Y(p) - (roof(p) - (.105 if not b.bed else .12)), r=.05)
    top = lambda p: k['high'] - (.150 if b.bed else .105) - Y(p)
    back_glass = (lambda p: (X(p) < b.top + .25) & (Y(p) > foot + .01)) if not b.bed else (lambda p: (X(p) < b.foot + .28) & (Y(p) > foot + .03) & (Z(p) < w - .30))
    cow = b.cow = lambda p, more=0.: X(p) - (b.cowl - .005 + more - .17 * (Z(p) / .7) ** 2.2)
    screen = lambda p: all_(Z(p) - (b.pane(Y(p)) - .055 - .05 * step(b.head, b.cowl, X(p))), Y(p) - (roof(p) - .05 - .0), cow(p), X(p) * 0 - .5 + 1.0 * (X(p) < b.head - .02), r=.05)
    hood = lambda p: all_(Z(p) - np.interp(X(p), [b.cowl - .1, e - .5, e - .1], [w - .150, w - .185, w - .30]), .062 - cow(p), X(p) - (e - .155 - .30 * (Z(p) / .8) ** 2.5), r=.05)
    clad = k.get('clad', 0)
    def black(p):
        d = Y(p) - (b.low + (.135 if clad else .055) + (.06 * (np.abs(X(p)) > e - .5) if False else 0))
        if clad: d = np.minimum(d, np.minimum(arch(b.xf, clad)(p), arch(b.xr, clad)(p)) + 1.0 * (Z(p) < .45))
        return d
    s = {}
    s['arch_r'], s['arch_f'] = where(lambda p: Z(p) > .45, arch(b.xr)), where(lambda p: Z(p) > .45, arch(b.xf))
    s['screen'] = where(lambda p: (Y(p) > b.belt(X(p)) - .06) & (X(p) > b.head - .1) & (X(p) < b.cowl + .2), screen)
    s['hood'] = where(lambda p: (X(p) > b.cowl - .35) & (Y(p) > b.lamp - .02), hood)
    s['dlo'] = where(side, dlo); s['front_door'] = where(side, front_door); s['rear_door'] = where(side, rear_door)
    s['front_glass'] = where(side, lambda p: all_(dlo(p) + .016, post + .040 - X(p), r=.03))
    s['rear_glass'] = where(side, lambda p: all_(dlo(p) + .016, X(p) - post + .040, rear_edge + (.045 if q else -.5) - X(p), r=.03))
    if q: s['quarter'] = where(side, lambda p: all_(dlo(p) + .016, X(p) - rear_edge + .012, r=.03))
    s['fuel'] = where(lambda p: side(p) & (X(p) < b.xr + .3), lambda p: all_(np.abs(X(p) - b.xr + (.36 if not b.bed else -.02)) - .075, np.abs(Y(p) - k['belt'][1] + .165) - .075, r=.05))
    s['lamp'] = where(ahead, lamp); s['grille'] = where(lambda p: ahead(p) & (X(p) > e - .4), grille); s['mouth'] = where(lambda p: X(p) > e - .5, mouth); s['vent'] = where(lambda p: X(p) > e - .6, vent)
    s['beam'] = where(ahead, lambda p: all_(lamp(p) + .012, np.abs(Y(p) - lamp_line(p) - .010) - .017, r=.008)); s['blink'] = where(ahead, lambda p: all_(lamp(p) + .010, np.abs(Y(p) - lamp_line(p) + .030) - .0065, r=.004))
    s['tail'] = where(lambda p: behind(p) & (X(p) < -e + .5), tail_lamp)
    turn = (lambda p: Y(p) - tl + (.045 if b.bed else .035)) if (b.bed or 'rows' in k) else (lambda p: Y(p) - tl - .05 * (sw(p) - .6) + .018)
    s['blink_r'] = where(lambda p: behind(p) & (X(p) < -e + .5), lambda p: all_(tail_lamp(p) + .012, turn(p), r=.01))
    if not b.bed: s['strip'] = where(lambda p: X(p) < -e + .4, lambda p: all_(np.abs(Y(p) - tl - (.012 if 'rows' not in k else -.02)) - .009, Z(p) - .62, r=.006))
    s['window'] = where(back_glass, lambda p: np.maximum(window(p), -top(p) * 0 - .5)); s['gate'] = where(behind, gate)
    if b.deck_high: s['gate'] = where(lambda p: behind(p) & (Y(p) < b.deck_high + .10), gate)
    if b.bed: s['gate'] = where(lambda p: X(p) < -e + .30, gate)
    s['crease'] = where(side, lambda p: all_(np.abs(Y(p) - b.belt(X(p)) + .185) - .027, X(p) - b.xf + .10, b.xr - .45 - X(p), r=.01))  # where the side folds
    s['fold'] = where(lambda p: s['crease'](p) < .004, lambda p: Y(p) - b.belt(X(p)) + .185)
    s['black'] = black; s['under'] = lambda p: Y(p) - (b.low + .03)
    s['skid'] = where(lambda p: np.abs(X(p)) > e - .45, lambda p: all_(Y(p) - (b.low + .10), Z(p) - .52, r=.03) if clad else np.full(len(p), .5))
    b.post, b.rear_edge, b.sill = post, rear_edge, sill
    return s


class Node:
    def __init__(self, name, parent=None, at=(0, 0, 0), material=SOLID, turn=None):
        self.name, self.parent, self.at, self.material, self.turn, self.bits = name, parent, np.array(at, float), material, turn, []

    def add(self, shape, look, skin=False):
        """Points are in car measures, whatever the node's place."""
        v, n, t = shape
        if len(t) == 0: return
        v, t, n = mesh.compact(v, t, n); self.bits.append([v, n, t, look, skin, None])

    def add2(self, shape, look, skin=False):
        self.add(shape, look, skin); self.add(flip(shape), look, skin)


def flip(shape):
    v, n, t = shape; m = np.array([1, 1, -1])
    return v * m, n * m, t[:, ::-1]


def sunk(shape, depth, way=None):
    """The piece moved inwards, and the wall around it."""
    a, n, b = shape; d = -n if way is None else np.broadcast_to(np.array(way, float), a.shape); q = a + d * depth; e = mesh.border(b)
    e = e[~((np.abs(a[e[:, 0], 2]) < 1e-6) & (np.abs(a[e[:, 1], 2]) < 1e-6))]; w = np.vstack([a[e[:, 0]], a[e[:, 1]], q[e[:, 1]], q[e[:, 0]]]); m = len(e); i = np.arange(m)
    wt = np.vstack([np.stack([i, i + m, i + 2 * m], 1), np.stack([i, i + 2 * m, i + 3 * m], 1)])
    return (q, n, b), (w, mesh.smooth_normals(w, wt), wt)


def wheels(r, style):
    """One wheel around the z axis, its outer side at +z. r: the radius of the tyre."""
    w, m = .105, r - .098; R = shapes.rot
    tyre = [(m + .002, -w * .88), (m + .02, -w), (r - .045, -w * 1.02), (r - .015, -w * .95), (r - .003, -w * .76), (r, -.04), (r, .04), (r - .003, w * .76), (r - .015, w * .95), (r - .045, w * 1.02), (m + .02, w), (m + .002, w * .88)]
    rim = [(m + .002, w * .88), (m - .001, w * .96), (m - .009, w * .98), (m - .015, w * .9), (m - .019, w * .75), (m - .025, .03), (m - .036, -.09)]
    out = [(shapes.lathe(tyre, 32), RUBBER), (shapes.lathe(rim, 32), ((.58, .60, .63), 0, .8, 0, .35)), (shapes.lathe([(m - .03, -.02), (.12, -.02), (.0005, -.02)], 16), ((.030, .032, .036), 0, .1, 0, 0)),
           (shapes.lathe([(.148, .012), (.150, .020), (.146, .026), (.075, .026), (.07, .04), (.0005, .042)], 18), ((.33, .33, .34), 0, .5, 0, .2)),
           (shapes.lathe([(.070, .03), (.068, .070), (.058, .078), (.030, .080), (.0005, .081)], 14, 30), ((.60, .62, .65), 0, .8, 0, .35))]
    n, pair = style; rr = np.array([.048, .10, .15, m - .045, m - .010]); z = np.array([.066, .074, .082, .088, .090])
    for i in range(n):
        for sg in (-1, 1) if pair else (0,):
            y = sg * np.array([.014, .019, .027, .038, .046]); a = R('z', 360 / n * i + 90); p = np.stack([rr, y, z], 1) @ a.T
            out.append((shapes.tube(p, .034 if pair else .062, .032, a @ np.array([0, 1, 0]), 6, 3.4, [1, .92, .84, .90, 1.1]), ((.62, .64, .67), 0, .9, 0, .4)))
    return out


def build(kind, view=False):
    t0 = time.time(); k = KINDS[kind]; b = Body(k); L = limits(b); e, half = b.end, b.half
    v, t = b.shell(.036 if b.bed else .040)
    cuts = [('arch_r', 0), ('arch_f', 0), ('black', 0), ('under', 0), ('skid', 0), ('screen', 0), ('hood', 0), ('hood', -.006), ('dlo', 0), ('front_door', 0), ('front_door', -.007), ('rear_door', 0), ('rear_door', -.007), ('front_glass', 0), ('rear_glass', 0), ('quarter', 0), ('fuel', 0), ('fuel', -.005),
            ('gate', 0), ('gate', -.007), ('window', 0), ('lamp', 0), ('beam', 0), ('blink', 0), ('grille', 0), ('mouth', 0), ('vent', 0), ('tail', 0), ('blink_r', 0), ('strip', 0), ('crease', 0), ('fold', 0)]
    fine = {'arch_r', 'arch_f', 'lamp', 'beam', 'blink', 'grille', 'mouth', 'vent', 'tail', 'blink_r', 'strip', 'fuel', 'dlo', 'window', 'gate', 'screen', 'black', 'front_glass', 'rear_glass', 'quarter'}
    for name, level in cuts:
        if name not in L: continue
        g = lambda p, h=L[name], l=level: h(p) - l
        if name in fine and level == 0: v, t = mesh.refine(v, t, g, b.onto, .020 if name not in ('beam', 'blink', 'strip', 'blink_r', 'lamp') else .014, .012)
        v, t = mesh.cut(v, t, g, b.onto)
    c = v[t].mean(1); D = {n: h(c) for n, h in L.items()}; no = np.full(len(t), .5); d = lambda n: D.get(n, no); facing = b.normal(c)
    zone, part = np.full(len(t), 'paint', object), np.full(len(t), 'body', object)
    zone[d('black') < 0] = 'black'; zone[d('skid') < 0] = 'skid'
    part[d('front_door') < 0] = 'front_door'; part[d('rear_door') < 0] = 'rear_door'; part[d('hood') < 0] = 'hood'; gate = (d('gate') < 0) & ((d('tail') > 0) | (not b.bed) & (np.abs(c[:, 2]) < half - .27)); part[gate] = 'gate'
    zone[d('dlo') < 0] = 'trim'
    for n in ('front_glass', 'rear_glass', 'quarter'): zone[d(n) < 0] = 'glass'
    cow = b.cow(c); zone[(cow > 0) & (cow < .062) & (c[:, 1] > b.lamp + .02) & (c[:, 2] < half - .17) & (d('hood') > 0)] = 'cowl'
    zone[d('screen') < 0] = 'screen'
    for n in ('lamp', 'beam', 'blink', 'grille', 'mouth', 'vent', 'strip', 'tail', 'blink_r', 'window'): zone[d(n) < 0] = n
    for n, lo, hi in (('front_door', -.007, 0), ('rear_door', -.007, 0), ('hood', -.006, 0), ('fuel', -.005, 0), ('gate', -.007, 0)):
        m = (d(n) > lo) & (d(n) < hi) & ~np.isin(zone, ['lamp', 'beam', 'blink', 'tail', 'blink_r', 'strip', 'glass', 'screen', 'window', 'grille']); zone[m] = 'gap'
        if n != 'fuel': part[m] = 'body'
    if b.bed:
        m = (c[:, 0] < b.foot - .10) & (c[:, 1] < b.belt(c[:, 0]) - .012) & (c[:, 2] < half - .10) & (c[:, 0] > -e + .092 + .185 * (c[:, 2] / .8) ** 2.1) & (c[:, 1] > b.belt(c[:, 0]) - .49); zone[m] = 'bed'
    hole = (d('arch_r') < 0) | (d('arch_f') < 0); zone[hole] = 'hole'
    zone[(d('under') < 0) & (facing[:, 1] < -.6) & ~hole] = 'under'
    names = sorted(set(zip(part, zone))); number = np.array([names.index(q) for q in zip(part, zone)]) * 16 + ((d('crease') < 0) & (d('fold') < 0)) * 8 + (d('crease') < 0) * 4 + (d('arch_r') < 0) * 1 + (d('arch_f') < 0) * 2; raw = len(t)
    v, t, number = mesh.simplify(v, t, number, b.normal, .0013); part, zone = (np.array([q[i] for q in names], object)[number // 16] for i in (0, 1)); edge = {'arch_r': t[number & 1 > 0], 'arch_f': t[number & 2 > 0]}
    if view: print(f'  skin: {raw} -> {len(t)} triangles, {time.time() - t0:.0f} s')
    piece = {}
    for p in set(part):
        for z in set(zone[part == p]) - {'hole'}:
            a, i = mesh.compact(v, t[(part == p) & (zone == z)]); n = b.normal(a); n[np.abs(a[:, 2]) < 1e-6, 2] = 0; n /= np.maximum(np.linalg.norm(n, axis=1, keepdims=True), 1e-9); piece[p, z] = (a, n, i)
    whole = lambda p: (lambda a, i: (a, b.normal(a), i))(*mesh.compact(v, t[part == p]))

    # ---- the tree of parts
    nodes = []
    def node(*a, **q): nodes.append(Node(*a, **q)); return nodes[-1]
    root = node('RootNode'); B = node('Body', root); shell = node('Body_01', B); front_window = node('Front_Window', B, material=WINDOW); inner = node('Interior_hide', B); doors = {}
    for s, sg in (('L', -1), ('R', 1)):
        for n, x in (('Front', b.xf - b.arch - .09), ('Rear', b.post - .01)):
            o = node(f'{s}{n}_Door', root, (x, .7, sg * (half - .06)), turn=('y', sg * 58)); doors[s, n] = o, node(f'{s}{n}_Door_01', o, o.at), node(f'{s}{n}_Door_Window', o, o.at, WINDOW), node(f'{s}{n}_Door_Inside_hide', o, o.at)
    if b.bed: place, turn = (-e + .10, b.low + .35, 0), ('z', 88)
    elif b.deck_high: place, turn = (b.foot - .03, b.deck_high - .01, 0), ('z', -64)
    else: place, turn = (b.top - .01, k['high'] - k['roof'] - .035, 0), ('z', -78)
    trunk = node('Trunk_Lid', root, place, turn=turn); trunk1 = node('Trunk_Lid_01', trunk, trunk.at); rear_window = node('Rear_Window', B if b.bed or b.deck_high else trunk, (0, 0, 0) if b.bed or b.deck_high else trunk.at, WINDOW)
    trunk_in = node('Trunk_Lid_Inside_hide', trunk, trunk.at); across = node('Trunk_Tail_Lights', trunk, trunk.at, LAMP); hood = node('Bonnet', root, (b.cowl + .05, k['hood'][1] - .02, 0), turn=('z', 46)); hood1 = node('Bonnet_01', hood, hood.at); hood_in = node('Bonnet_Inside_hide', hood, hood.at)
    lamps = {(n, s): node(f'{s}{n}', root, material=LAMP) for n in ('Front_Turn_Light', 'Head_Light', 'Rear_Turn_Light', 'Tail_Lights') for s in 'LR'}; third = node('Third_Tail_Lights', B if b.bed or b.deck_high else trunk, (0, 0, 0) if b.bed or b.deck_high else trunk.at, LAMP)
    def both(pair, shape, look, skin=False): pair[1].add(shape, look, skin); pair[0].add(flip(shape), look, skin)
    pair = lambda n: (lamps[n, 'L'], lamps[n, 'R']); has = piece.get
    LOOK = dict(paint=PAINT, black=BLACK, skid=SILVER, trim=PIANO, gap=GAP, cowl=BLACK, under=GAP, bed=BLACK)
    for (p, z), s in piece.items():
        if z in LOOK:
            if p == 'body': shell.add2(sunk(s, .006)[0] if z == 'gap' else s, LOOK[z], True)
            if p == 'hood': hood1.add2(s, LOOK[z], True)
            if p == 'gate': trunk1.add2(s, LOOK[z], True)
        if p in ('front_door', 'rear_door'):
            n = 'Front' if p[0] == 'f' else 'Rear'; o = [doors[s_, n] for s_ in 'LR']
            if z == 'glass': both([x[2] for x in o], s, GLASS)
            elif z in LOOK: both([x[1] for x in o], s, LOOK[z], True)
            if z in LOOK and z not in ('gap', 'under'): both([x[3] for x in o], sunk(s, .045)[0], CABIN)
            if z == 'paint': both([x[3] for x in o], sunk(whole(p), .045)[1], CABIN)
        if p == 'body' and z == 'glass': front_window.add2(s, GLASS)  # the small pane behind the rear door
        if z == 'screen': front_window.add2(s, GLASS)
        if z == 'window': rear_window.add2(s, GLASS)
        if z == 'strip':
            q, w = sunk(s, -.006); (across if p == 'gate' else trunk1).add2(q, RED); trunk1.add2(w, PIANO) if p == 'gate' else shell.add2(w, PIANO)
    trunk_in.add2(sunk(whole('gate'), .05)[1], CABIN); hood_in.add2(sunk(whole('hood'), .03)[1], CABIN)
    for z in ('paint', 'black', 'strip'):
        if has(('gate', z)): trunk_in.add2(sunk(piece['gate', z], .05)[0], CABIN)
        if has(('hood', z)): hood_in.add2(sunk(piece['hood', z], .03)[0], CABIN)

    # ---- wheel houses
    for n, x in (('arch_r', b.xr), ('arch_f', b.xf)):
        a, i = mesh.compact(v, edge[n]); g = mesh.border(i); m = a[g].mean(1); g = g[(m[:, 1] > b.low + .06) & (np.abs(m[:, 2]) > .5)]; deep = a.copy(); deep[:, 2] = .48; m = len(g); j = np.arange(m)
        lip = a.copy(); lip[:, 2] -= .035; r = np.hypot(a[:, 0] - x, a[:, 1] - b.wheel)[:, None]; lip[:, :2] += (np.array([x, b.wheel]) - a[:, :2]) / r * .010
        for p0, p1, look in ((a, lip, BLACK), (lip, deep, GAP)):
            w = np.vstack([p0[g[:, 0]], p0[g[:, 1]], p1[g[:, 1]], p1[g[:, 0]]]); wt = np.vstack([np.stack([j, j + m, j + 2 * m], 1), np.stack([j, j + 2 * m, j + 3 * m], 1)])[:, ::-1]; shell.add2((w, mesh.smooth_normals(w, wt), wt), look)
        an = np.radians(np.arange(0, 181, 20)); rim = np.stack([x + (b.arch + .02) * np.cos(an), b.wheel + (b.arch + .02) * np.sin(an), np.full(len(an), .48)], 1); n_ = len(an); shell.add2((np.vstack([rim, [[x, b.wheel, .48]]]), np.tile([0., 0, 1], (n_ + 1, 1)), np.array([[i, i + 1, n_] for i in range(n_ - 1)])), GAP)

    # ---- face and back
    def at(x, y, z): return b.onto(np.array([[x, y, z]], float))[0]
    def line(pts, tall, deep, look, to, out=0., n=8, two=True):
        p = b.onto(np.array(pts, float)); p = p + b.normal(p) * out; (to.add2 if two else to.add)(shapes.tube(p, tall, deep, (0, 1, 0), n, 4.), look)
    for z, depth in (('grille', .030), ('mouth', .05), ('vent', .03)):
        for p in ('body', 'hood'):
            if has((p, z)): q, w = sunk(piece[p, z], depth, (-1, 0, 0)); shell.add2(q, DARK); shell.add2(w, PIANO)
    clad = 'clad' in k; reach = lambda y: .40 - .30 * max(b.lamp - y, 0)
    for y in np.linspace(b.lamp + .008, b.lamp - (.110 if clad else .062), 5 if clad else 4): line([(e, y, z) for z in np.linspace(0, reach(y), 9)], .010, .012, ((.16, .165, .175), 0, .8, 0, .3), shell, -.012)
    for y in np.linspace(b.low + .235, b.low + .125, 3): line([(e, y, z) for z in np.linspace(0, .40 + .75 * (b.low + .275 - y) - .03, 9)], .016, .015, ((.10, .104, .112), 0, .6, 0, .1), shell, -.028)
    for z in ('lamp', 'beam', 'blink'):
        if has(('body', z)):
            if z == 'lamp': q, w = sunk(piece['body', z], .012); shell.add2(q, ((.07, .075, .085), 0, 1, 0, .25)); shell.add2(w, PIANO)
            else: both(pair('Head_Light' if z == 'beam' else 'Front_Turn_Light'), sunk(piece['body', z], .006)[0], BRIGHT if z == 'beam' else AMBER)
    for z in ('tail', 'blink_r'):
        for p in ('body', 'gate'):
            if has((p, z)): both(pair('Tail_Lights' if z == 'tail' else 'Rear_Turn_Light'), piece[p, z], RED if z == 'tail' else ((.50, .20, .12), 0, 1, 1, 0))
    def plate(to, p, right, up, w=.42, h=.125):
        o = lambda a, c: [(-a, -c), (a, -c), (a, c), (-a, c)]; to.add(shapes.slab(o(w / 2, h / 2), .012, p, right, up), ((.70, .71, .73), 0, .3, 0, 0)); to.add(shapes.slab(o(w / 2 - .006, h / 2 - .006), .0135, p, right, up), ((.045, .047, .052), 0, .3, 0, 0))
    p = at(e, b.low + .30, 0); plate(shell, p + (-.008, 0, 0), (0, 0, -1), (0, 1, 0))
    y = b.low + .46 if b.deck_high or b.bed else (b.tail_line + b.low + .33) / 2 + .02; p = at(-e, y, 0); n = b.normal(p[None])[0]; up = np.cross((0, 0, -1), n); plate(trunk1, p + n * .002, (0, 0, 1), up / np.linalg.norm(up))
    a = np.linspace(-.13, .13, 8)
    if b.bed or b.deck_high: p = np.stack([np.full(8, b.top - .02 if b.deck_high else b.foot + .02), np.full(8, k['high'] - k['roof'] - (.10 if b.deck_high else .055)), a], 1)
    else: p = np.stack([np.full(8, b.top - .09), np.full(8, k['high'] - k['roof'] - .035), a], 1)
    third.add(shapes.tube(b.onto(p), .012, .014, (0, 1, 0), 6, 5.), RED)
    if b.bed:  # a step under the gate
        shell.add(shapes.box((.10, .10, 1.30), (-e + .015, b.low + .14, 0), .03, 2), CHROME)

    # ---- handles, mirrors, rails, wipers
    for n, x in (('Front', b.post + .075), ('Rear', max(b.rear_edge, b.xr + b.arch * .75) + (.09 if not b.bed else .07))):
        y = float(b.belt(np.array(x))) - .105; q = np.array([[x, y, half], [x + .02, y, half], [x + .07, y - .002, half], [x + .14, y - .004, half], [x + .19, y - .006, half], [x + .21, y - .006, half]]); q = b.onto(q); q = q + b.normal(q) * np.array([.002, .020, .027, .027, .020, .002])[:, None]
        both([doors[s, n][1] for s in 'LR'], shapes.tube(q, .030, .016, (0, 1, 0), 8, 3., [.7, 1, 1, 1, 1, .7]), PAINT)
    mir = lambda p: np.stack([np.where(p[:, :, 0] < 0, p[:, :, 0] * .55, p[:, :, 0] * (1 - .25 * (p[:, :, 2] / .11) ** 2)), p[:, :, 1] * (1 - .16 * p[:, :, 2] / .11) + .10 * p[:, :, 2], p[:, :, 2]], -1)
    md = [doors[s, 'Front'][1] for s in 'LR']; mx = b.cowl - .46; my = float(b.belt(np.array(mx))) + .095; mz = half + .075
    both(md, shapes.ellipsoid((.165, .150, .215), (mx, my, mz), 20, 13, 2.8, mir), PAINT); both(md, shapes.slab([(x * .092, y * .062) for x, y in ((-.95, -.8), (-.8, -1), (.8, -.85), (1, -.6), (.95, .7), (.75, .95), (-.75, 1), (-1, .7))], .006, (mx - .050, my + .005, mz + .002), (0, .1, 1), (0, 1, -.1)), ((.30, .33, .37), 0, 1, 0, .8))
    both(md, shapes.tube([(mx + .045, my - .085, half - .09), (mx + .035, my - .075, half - .02), (mx + .02, my - .060, half + .04)], .07, .038, (1, 0, 0), 8), BLACK)
    if 'rails' in k:
        x = np.linspace(b.top + .22, b.head - .16, 9); q = b.onto(np.stack([x, np.full(9, k['high']), np.full(9, half - .365)], 1)); q[:, 1] += [.002, .030, .042, .046, .046, .044, .038, .024, .002]; shell.add2(shapes.tube(q, .034, .022, (0, 0, 1), 8, 3.), SILVER)
    for z0, z1 in ((.52, -.05), (-.10, -.60)):
        z = np.linspace(z0, z1, 7); q = b.onto(np.stack([b.cowl - .03 - .17 * (np.abs(z) / .7) ** 2.2, np.full(7, k['hood'][1] + .02), z], 1)); q += b.normal(q) * .010; shell.add(shapes.tube(q, .014, .014, (0, 1, 0), 6), BLACK)
    q = at(b.top + (.18 if not b.deck_high else .10), k['high'], 0); shell.add(shapes.ellipsoid((.15, .065, .034), q + (0, .020, 0), 12, 7, 2.2, lambda p: np.stack([p[..., 0] - .5 * p[..., 1], p[..., 1], p[..., 2]], -1)), PAINT)

    # ---- inside
    for z in ('paint', 'trim', 'black', 'cowl', 'under'):
        if has(('body', z)): a, n, i = piece['body', z]; m = a[i].mean(1); s = (m[:, 0] > (b.foot if b.bed else -e + .22)) & (m[:, 0] < b.cowl + .02) & (m[:, 1] > b.low + .06); inner.add2(sunk((a, n, i[s]), .05)[0], CABIN)
    for p in ('front_door', 'rear_door', 'gate', 'hood'): inner.add2(sunk(whole(p), .055)[1], CABIN)
    I = lambda size, at, r=.03, look=CABIN, turn=None, two=False, seg=1: (inner.add2 if two else inner.add)(shapes.box(size, at, r, seg, turn), look); R = shapes.rot; ground = b.low + .09; w = 2 * half
    back = b.foot + .10 if b.bed else -e + .35; I((b.cowl - back, .05, w - .34), ((b.cowl + back) / 2, ground, 0), .01); dash = k['belt'][0] - .02
    I((.42, .30, w - .44), (b.cowl - .12, ground + .21, 0), .05); I((.44, .32, w - .40), (b.cowl - .24, dash - .15, 0), .09, seg=2); I((.03, .16, .34), (b.cowl - .47, dash - .015, 0), .012, ((.03, .032, .036), 0, .7, 0, 0)); I((.95, .26, .22), (b.cowl - 1.05, ground + .15, 0), .05)
    hip = ground + .26; first = b.post + .16; tall = min(k['high'] - .33 - hip, .66)
    def seat(x, z, wide, two, small=1.):
        I((.52 * small, .17, wide), (x, hip, z), .07, CLOTH, two=two, seg=2); I((.15, tall * small, wide - .02), (x - .28 * small, hip + tall * .5 * small, z), .06, CLOTH, R('z', 14), two, 2)
    seat(first, .36, .49, True); I((.09, .17, .25), (first - .385, hip + tall + .09, .36), .04, CLOTH, R('z', 10), True, 2); second = b.post - .68 if not b.bed else b.foot + .47
    seat(second, 0, w - .58, False)
    for z in (-.40, 0, .40): I((.08, .13, .23), (second - .375, hip + tall + .05, z), .035, CLOTH, R('z', 12))
    if k.get('rows'): seat(-e + .66, 0, w - .66, False, .88)
    elif not b.bed: I((.62, .34, w - .56), (-e + .62, ground + .17, 0), .04)
    I((.62, .28, 1.0), ((b.xf + e) / 2 - .16, b.lamp - .17, 0), .04, GAP); I((.40, .12, .46), (b.xf + .06, b.lamp + .005, .02), .03, BLACK)

    # ---- wheels
    style = dict(hatchback=(5, False), sedan=(5, True), suv=(5, True), mpv=(7, False), pickup=(6, False))[kind]; one = wheels(b.wheel, style); hub = half - .105
    for s, sg in (('L', -1), ('R', 1)):
        for n, x in (('Front', b.xf), ('Rear', b.xr)):
            o = np.array([x, b.wheel, sg * hub]); w_ = node(f'{s}{n}_Wheel', root, o); roll = node(f'{s}{n}_Wheel_Roll', w_, o)
            for shape, look in one: a, m, i = shape if sg > 0 else flip(shape); roll.add((a + o, m, i), look)
            shell.add(shapes.box((.10, .10, .30), (x, b.wheel, sg * (hub - .165)), .02, 1), GAP)
    nodes[:] = [n for n in nodes if n.bits or any(m.parent is n for m in nodes)]
    shade(nodes, b); size = write(nodes, os.path.join(OUT, kind + '.bin'))
    print(f'{kind}: {size[0]} points, {size[1]} triangles, {size[2]} KB, {time.time() - t0:.0f} s')
    if '--glb' in sys.argv: glb(nodes, os.path.join(ROOT, 'build', 'model', kind + '.glb'))
    if view:
        many = {}
        for n in nodes: q = n.name.lstrip('LR').replace('Front', '').replace('Rear', ''); many[q] = many.get(q, 0) + sum(len(x[2]) for x in n.bits)
        print('  ' + ', '.join(f'{q} {c}' for q, c in sorted(many.items(), key=lambda x: -x[1]) if c > 400))
        picture(nodes, os.path.join(ROOT, 'build', 'model', kind + '.png'))


def shade(nodes, b):
    """How open each place is to the light: looks from it a few steps outwards, whether the body or the ground is nearer than that."""
    for n in nodes:
        for q in n.bits:
            a, m, _, _, skin, _ = q; near = np.zeros(len(a)); all_ = 0
            for s in (.04, .10, .22, .42):
                p = a + m * s; near += np.clip(s - np.minimum(b.f(p) if skin or n.name.endswith('01') else s, p[:, 1]), 0, s) / s * .5 ** (s * 5); all_ += .5 ** (s * 5)
            q[5] = np.clip(1 - 1.05 * near / all_, .08, 1); inside = n.name.endswith('_hide')
            if inside: q[5] = np.clip(.30 + .55 * (a[:, 1] - b.low) / (b.k['high'] - b.low), 0, .85)


def quat(axis, deg):
    a = np.radians(deg) / 2; q = [0., 0, 0, np.cos(a)]; q['xyz'.index(axis)] = np.sin(a); return q


def write(nodes, path):
    """See Model.java."""
    vert, ind, first, base, tracks = [], [], 0, 0, []; head = struct.pack('>ii', 0x54525831, len(nodes))
    for i, n in enumerate(nodes):
        name = n.name.encode(); at = n.at - (n.parent.at if n.parent else 0); start = first
        for a, m, t, (rgb, paint, gloss, lit, metal), _, open_ in n.bits:
            c = len(a); by = lambda x: np.uint8(np.clip(np.round(np.broadcast_to(x, c).astype(float) * 255), 0, 255)); r = np.zeros(c, dtype=[('p', '<f4', 3), ('n', 'i1', 3), ('ao', 'u1'), ('c', 'u1', 4), ('m', 'u1', 4)])
            r['p'] = a - n.at; r['n'] = np.round(m * 127); r['ao'] = by(open_); r['c'] = np.stack([by(rgb[0]), by(rgb[1]), by(rgb[2]), by(paint)], 1); r['m'] = np.stack([by(gloss), by(lit), by(metal), by(0)], 1)
            vert.append(r); ind.append((t + base).astype('<i4').ravel()); base += c; first += t.size
        head += struct.pack('>H', len(name)) + name + struct.pack('>i', nodes.index(n.parent) if n.parent else -1) + struct.pack('>3f', *at) + struct.pack('>4f', 0, 0, 0, 1) + struct.pack('>iii', n.material if n.bits else -1, start, first - start)
        if n.turn: tracks.append((i, [quat(n.turn[0], n.turn[1] * s) for s in (0, .25, .5, .75, 1)]))
    head += struct.pack('>i', len(tracks))
    for i, q in tracks: head += struct.pack('>ibi', i, 1, len(q)) + b''.join(struct.pack('>4f', *x) for x in q)
    V, T = np.concatenate(vert), np.concatenate(ind)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as o: o.write(head + struct.pack('>ii', len(V), len(T)) + V.tobytes() + T.tobytes())
    return len(V), len(T) // 3, os.path.getsize(path) // 1024


NAMES = dict(LFront='fl', RFront='fr', LRear='rl', RRear='rr')


def glb(nodes, path):
    """The same car as others write one: y up, the front at +z, the names of docs/MODELS.md."""
    import json
    LOOKS = {id(PAINT): 'paint', id(GLASS): 'glass', id(RUBBER): 'rubber', id(CABIN): 'interior', id(CHROME): 'chrome', id(BLACK): 'black'}
    bins, views, accessors, meshes, materials, out, known, place = [], [], [], [], [], [], {}, {}
    def store(a, kind, comp, target, **more):
        b = a.tobytes(); b += b'\0' * (-len(b) % 4); views.append(dict(buffer=0, byteOffset=sum(map(len, bins)), byteLength=len(b), target=target)); bins.append(b)
        accessors.append(dict(bufferView=len(views) - 1, componentType=comp, count=len(a) if kind != 'SCALAR' else a.size, type=kind, **more)); return len(accessors) - 1
    turned = lambda p: np.stack([-p[:, 2], p[:, 1], p[:, 0]], 1).astype('<f4')
    def called(n):
        for a, b in NAMES.items():
            if n.name.startswith(a): return n.name[len(a) + 1:].lower().replace('_01', '_shell').replace('_hide', '').replace('door', 'door_' + b).replace('wheel', 'wheel_' + b, 1)
        q = n.name.lower().replace('_01', '_shell').replace('_hide', '').replace('bonnet', 'hood')
        return q[1:] + '_' + q[0] if n.name[0] in 'LR' and n.material == LAMP else q
    for i, n in enumerate(nodes):
        place[id(n)] = i; o = dict(name=called(n), translation=[float(x) for x in turned((n.at - (n.parent.at if n.parent else 0))[None])[0]]); prims = []
        for a, m, t, look, _, _ in n.bits:
            key = (repr(look), n.material)
            if key not in known:
                (rgb, paint, gloss, lit, metal) = look; m_ = dict(name=LOOKS.get(id(look), 'part') + ('' if id(look) in LOOKS else f'_{len(known)}'), pbrMetallicRoughness=dict(baseColorFactor=[round(float(c) ** 2.2, 4) for c in rgb] + [.35 if n.material == WINDOW else 1.], metallicFactor=float(metal), roughnessFactor=round(1 - float(gloss), 2)))
                if n.material == WINDOW: m_['alphaMode'] = 'BLEND'
                known[key] = len(materials); materials.append(m_)
            v = turned(a - n.at); prims.append(dict(attributes=dict(POSITION=store(v, 'VEC3', 5126, 34962, min=[float(x) for x in v.min(0)], max=[float(x) for x in v.max(0)]), NORMAL=store(turned(m), 'VEC3', 5126, 34962)), indices=store(t.astype('<u4').ravel(), 'SCALAR', 5125, 34963), material=known[key]))
        if prims: o['mesh'] = len(meshes); meshes.append(dict(name=o['name'], primitives=prims))
        kids = [j for j, x in enumerate(nodes) if x.parent is n]
        if kids: o['children'] = kids
        out.append(o)
    head = json.dumps(dict(asset=dict(version='2.0', generator='Anima tools/model/generic.py'), scene=0, scenes=[dict(nodes=[0])], nodes=out, meshes=meshes, materials=materials, accessors=accessors, bufferViews=views, buffers=[dict(byteLength=sum(map(len, bins)))]), separators=(',', ':')).encode()
    head += b' ' * (-len(head) % 4); body = b''.join(bins); os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'wb') as f: f.write(struct.pack('<III', 0x46546C67, 2, 28 + len(head) + len(body)) + struct.pack('<II', len(head), 0x4E4F534A) + head + struct.pack('<II', len(body), 0x004E4942) + body)
    print(f'  {os.path.relpath(path, ROOT)}: {os.path.getsize(path) // 1024} KB')


def picture(nodes, path):
    """A quick look from three sides, without the launcher's light."""
    import cv2
    rows = []
    for yaw, pitch in ((35, 12), (90, 2), (145, 14)):
        W, H = 1100, 560; im = np.full((H, W, 3), 46, np.uint8); a, q = np.radians(yaw), np.radians(pitch); r = np.array([[np.sin(a), 0, -np.cos(a)], [-np.sin(q) * np.cos(a), np.cos(q), -np.sin(q) * np.sin(a)], [np.cos(q) * np.cos(a), np.sin(q), np.cos(q) * np.sin(a)]]); tri = []
        for n in nodes:
            if n.name.endswith('_hide'): continue
            for v, m, t, look, _, o in n.bits:
                p = (v - (0, .75, 0)) @ r.T; s = 215 / (1 - p[:, 2] / 9) ; xy = np.stack([W / 2 + p[:, 0] * s, H / 2 - p[:, 1] * s], 1); f = np.cross(p[t[:, 1]] - p[t[:, 0]], p[t[:, 2]] - p[t[:, 0]])[:, 2]
                g = (m @ r.T); lit = (.35 + .45 * np.clip(g[:, 1] * .7 + g[:, 2] * .5, 0, 1) + .35 * np.clip(g[:, 1], 0, 1) ** 6) * (.45 + .55 * o); col = np.array((.42, .45, .50) if look[1] else look[0]); e = lit[t].mean(1)
                k = f > 0; tri += list(zip(p[t[k], 2].mean(1) , xy[t[k]], (np.clip(e[k, None] * col * 255 * 1.5 + (18 if n.material == WINDOW else 0), 0, 255))[:, ::-1]))
        for _, xy, c in sorted(tri, key=lambda x: x[0]): cv2.fillConvexPoly(im, np.round(xy * 16).astype(np.int32), c.tolist(), cv2.LINE_AA if False else 8, 4)
        rows.append(im)
    os.makedirs(os.path.dirname(path), exist_ok=True); cv2.imwrite(path, np.vstack(rows))


if __name__ == '__main__':
    names = [a for a in sys.argv[1:] if not a.startswith('--')] or list(KINDS)
    for name in names: build(name, '--view' in sys.argv)
