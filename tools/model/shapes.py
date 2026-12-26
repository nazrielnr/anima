"""Simple solids: lathe, sweep, rounded box, plate with an outline. Each returns (points, normals, triangles)."""
import numpy as np
from mesh import smooth_normals


def grid(p, wrap_u=False, wrap_v=False):
    """A sheet through points [u][v]; the normal is du x dv."""
    a, b = p.shape[:2]; i = np.arange(a * b).reshape(a, b)
    if wrap_u: i = np.vstack([i, i[:1]])
    if wrap_v: i = np.hstack([i, i[:, :1]])
    q = np.stack([i[:-1, :-1], i[1:, :-1], i[1:, 1:], i[:-1, 1:]], -1).reshape(-1, 4)
    t = np.vstack([q[:, [0, 1, 2]], q[:, [0, 2, 3]]]); v = p.reshape(-1, 3)
    return v, smooth_normals(v, t), t


def flat(v, t):
    """Every triangle with its own corners, for sharp edges."""
    p = v[t].reshape(-1, 3); t = np.arange(len(p)).reshape(-1, 3)
    return p, smooth_normals(p, t), t


def sharp(v, t, angle=40):
    """Normals smooth over soft bends, separate over hard ones."""
    f = np.cross(v[t[:, 1]] - v[t[:, 0]], v[t[:, 2]] - v[t[:, 0]]); u = f / np.maximum(np.linalg.norm(f, axis=1, keepdims=True), 1e-15)
    key = np.unique(np.round(v, 6), axis=0, return_inverse=True)[1].ravel(); at = {}
    for i, tri in enumerate(t):
        for c in tri: at.setdefault(key[c], []).append(i)
    lim = np.cos(np.radians(angle)); P, N, seen, T = [], [], {}, []
    for i, tri in enumerate(t):
        row = []
        for c in tri:
            near = [j for j in at[key[c]] if u[j] @ u[i] > lim]
            n = f[near].sum(0); n = n / max(np.linalg.norm(n), 1e-15); k = (key[c],) + tuple(np.round(n, 2))
            if k not in seen: seen[k] = len(P); P.append(v[c]); N.append(n)
            row.append(seen[k])
        T.append(row)
    return np.array(P), np.array(N), np.array(T)


def lathe(profile, n=40, angle=35):
    """profile: (radius, z) pairs, turned about the z axis."""
    a = np.linspace(0, 2 * np.pi, n, endpoint=False); r = np.array(profile, float)
    p = np.stack([np.outer(np.cos(a), r[:, 0]), np.outer(np.sin(a), r[:, 0]), np.tile(r[:, 1], (n, 1))], -1)
    v, _, t = grid(p, wrap_u=True)
    return sharp(v, t, angle)


def box(size, at=(0, 0, 0), r=.02, seg=2, turn=None):
    """A box with round edges."""
    s = np.array(size, float) / 2; r = min(r, s.min() * .999); k = 2 * seg + 2
    g = np.r_[np.linspace(-1, -.0001, seg + 1), np.linspace(.0001, 1, seg + 1)]; V, N, T = [], [], []
    for ax in range(3):
        for sg in (-1, 1):
            u, w = np.meshgrid(g, g, indexing='ij'); q = np.zeros((k, k, 3)); q[..., ax] = sg
            q[..., (ax + 1) % 3], q[..., (ax + 2) % 3] = u * sg, w
            core = np.sign(q) * (s - r); core[..., ax] = sg * (s[ax] - r)
            d = q.copy()
            for o in ((ax + 1) % 3, (ax + 2) % 3): d[..., o] = np.sign(q[..., o]) * np.tan(np.abs(np.where(np.abs(q[..., o]) < .001, 0, q[..., o])) * np.pi / 4)
            d /= np.linalg.norm(d, axis=-1, keepdims=True)
            v, _, t = grid(core + d * r); T.append(t + sum(map(len, V))); V.append(v); N.append(d.reshape(-1, 3))
    v, n, t = np.vstack(V), np.vstack(N), np.vstack(T)
    if turn is not None: v, n = v @ turn.T, n @ turn.T
    return v + np.array(at), n, t


def rot(axis, deg):
    a = np.radians(deg); c, s = np.cos(a), np.sin(a); i, j = {'x': (1, 2), 'y': (2, 0), 'z': (0, 1)}[axis]
    m = np.eye(3); m[i, i] = m[j, j] = c; m[i, j], m[j, i] = -s, s
    return m


def tube(path, w, h, side, n=8, power=2.6, taper=None):
    """A bar along points: w along side, h across both."""
    p = np.array(path, float); d = np.gradient(p, axis=0); d /= np.linalg.norm(d, axis=1, keepdims=True)
    s = np.broadcast_to(np.array(side, float), p.shape); s = s - (s * d).sum(1, keepdims=True) * d; s /= np.linalg.norm(s, axis=1, keepdims=True)
    u = np.cross(d, s); a = np.linspace(0, 2 * np.pi, n, endpoint=False) + np.pi / n
    c, q = [np.sign(f(a)) * np.abs(f(a)) ** (2 / power) for f in (np.cos, np.sin)]
    k = np.ones(len(p)) if taper is None else np.array(taper, float)
    g = p[:, None] + (k[:, None] * w / 2)[..., None] * c[None, :, None] * s[:, None] + (k[:, None] * h / 2)[..., None] * q[None, :, None] * u[:, None]
    v, _, t = grid(g, wrap_v=True); m = len(p) * n
    v = np.vstack([v, p[:1], p[-1:]]); i = np.arange(n); j = (i + 1) % n; e = (len(p) - 1) * n
    t = np.vstack([t, np.stack([np.full(n, m), i, j], 1), np.stack([np.full(n, m + 1), e + j, e + i], 1)])
    return sharp(v, t[:, ::-1], 50)


def slab(outline, depth, at, right, up, bulge=0.):
    """A flat shape with an edge; its face looks along right x up."""
    o = np.array(outline, float); n = len(o); r, u = np.array(right, float), np.array(up, float); f = np.cross(r, u)
    from scipy.spatial import Delaunay
    from skimage.measure import points_in_poly
    t = Delaunay(o).simplices; t = t[points_in_poly(o[t].mean(1), o)]
    a, b = o[t[:, 1]] - o[t[:, 0]], o[t[:, 2]] - o[t[:, 0]]; w = a[:, 0] * b[:, 1] - a[:, 1] * b[:, 0] < 0; t[w] = t[w][:, ::-1]
    p = np.array(at) + o[:, :1] * r + o[:, 1:] * u; top = p + f * depth
    area = (o[:, 0] * np.roll(o[:, 1], -1) - np.roll(o[:, 0], -1) * o[:, 1]).sum(); i = np.arange(n); j = (i + 1) % n
    if area < 0: i, j = j, i
    wall = np.vstack([np.stack([i, j, n + j], 1), np.stack([i, n + j, n + i], 1)])
    return flat(np.vstack([p, top]), np.vstack([t + n, wall]))


def ellipsoid(size, at, n=14, m=9, power=2.0, bend=None):
    a = np.linspace(0, 2 * np.pi, n, endpoint=False); b = np.linspace(-np.pi / 2, np.pi / 2, m); g = lambda x: np.sign(x) * np.abs(x) ** (2 / power)
    d = np.stack([np.outer(g(np.cos(a)), g(np.cos(b))), np.outer(g(np.sin(a)), g(np.cos(b))), np.tile(g(np.sin(b)), (n, 1))], -1)
    p = d * np.array(size) / 2
    if bend: p = bend(p)
    v, _, t = grid(p + np.array(at), wrap_u=True)
    return sharp(v, t, 70)
