"""Cutting and refining triangles along curves."""
import numpy as np


def edges(t):
    e = np.sort(np.stack([t[:, [0, 1]], t[:, [1, 2]], t[:, [2, 0]]], 1).reshape(-1, 2), 1)
    u, i = np.unique(e, axis=0, return_inverse=True)
    return u, i.reshape(-1, 3)


def divide(v, t, e, te, mask, at):
    """Splits the marked edges at the given places; neighbours stay joined."""
    ids = np.full(len(e), -1); ids[mask] = len(v) + np.arange(mask.sum())
    v = np.vstack([v, at]); m = ids[te]; k = (m >= 0).sum(1); out = [t[k == 0]]
    for r in range(3):  # turned so that every case is written once
        a, b, c = (t[:, (r + i) % 3] for i in range(3)); x, y, z = (m[:, (r + i) % 3] for i in range(3))
        s = (k == 1) & (x >= 0)
        out += [np.stack([a, x, c], 1)[s], np.stack([x, b, c], 1)[s]]
        s = (k == 2) & (z < 0)
        out += [np.stack([x, b, y], 1)[s], np.stack([a, x, y], 1)[s], np.stack([a, y, c], 1)[s]]
    s = k == 3; x, y, z = m.T
    out += [np.stack(q, 1)[s] for q in ((t[:, 0], x, z), (x, t[:, 1], y), (z, y, t[:, 2]), (x, y, z))]
    return v, np.vstack(out)


def refine(v, t, g, onto, size, band):
    """Edges near the line g = 0 become no longer than size."""
    for _ in range(4):
        e, te = edges(t); d = np.linalg.norm(v[e[:, 0]] - v[e[:, 1]], axis=1); a = g(v)
        near = (np.abs(a[e]).min(1) < band) | (a[e[:, 0]] * a[e[:, 1]] < 0)
        m = near & (d > size * 1.35)
        if not m.any(): break
        v, t = divide(v, t, e, te, m, onto(v[e[m]].mean(1)))
    return v, t


def cut(v, t, g, onto):
    """Afterwards no triangle crosses g = 0."""
    a = g(v); a[np.abs(a) < 4e-4] = 0
    e, te = edges(t); m = a[e[:, 0]] * a[e[:, 1]] < 0
    if not m.any(): return v, t
    p, q = v[e[m, 0]].copy(), v[e[m, 1]].copy(); gp, gq = a[e[m, 0]].copy(), a[e[m, 1]].copy()
    for _ in range(5):
        x = p + (q - p) * np.clip(gp / (gp - gq), .02, .98)[:, None]; gx = g(x); s = gx * gp > 0
        p[s], gp[s] = x[s], gx[s]; q[~s], gq[~s] = x[~s], gx[~s]
        gq = np.where(gq == gp, gq + 1e-9, gq)
    return divide(v, t, e, te, m, onto(x))


def border(t):
    """Edges with a triangle at one side only, in its direction."""
    e = np.stack([t[:, [0, 1]], t[:, [1, 2]], t[:, [2, 0]]], 1).reshape(-1, 2)
    u, i, n = np.unique(np.sort(e, 1), axis=0, return_inverse=True, return_counts=True)
    return e[n[i.ravel()] == 1]


def compact(v, t, *more):
    u, i = np.unique(t, return_inverse=True)
    return (v[u], i.reshape(-1, 3)) + tuple(m[u] for m in more)


def smooth_normals(v, t):
    f = np.cross(v[t[:, 1]] - v[t[:, 0]], v[t[:, 2]] - v[t[:, 0]]); n = np.zeros_like(v)
    for k in range(3): np.add.at(n, t[:, k], f)
    return n / np.maximum(np.linalg.norm(n, axis=1, keepdims=True), 1e-12)


def simplify(v, t, label, normal, near, bend=.02, far=.30, passes=60):
    """Takes out points that the shape does not need. Borders between labels stay lines: their points only move along them, and where three meet nothing moves.
    near: how far the skin may lie from where it was; bend: how much a turning of the light counts, in metres for a right angle; far: no edge becomes longer than this."""
    from scipy.sparse import coo_matrix
    N = len(v); n = normal(v); rng = np.random.default_rng(1)
    def fields(t):
        x = np.cross(v[t[:, 1]] - v[t[:, 0]], v[t[:, 2]] - v[t[:, 0]]); a = np.linalg.norm(x, axis=1); return x / np.maximum(a, 1e-14)[:, None], a / 2
    def sided(t, label):
        """Edges as pairs, and which of them lie between two labels or have one side only."""
        h = np.stack([t[:, [0, 1]], t[:, [1, 2]], t[:, [2, 0]]], 1).reshape(-1, 2); l = np.repeat(label, 3); lo, hi = h.min(1), h.max(1); o = np.argsort(lo * N + hi, kind='stable'); key = (lo * N + hi)[o]; first = np.r_[True, key[1:] != key[:-1]]
        start = np.flatnonzero(first); count = np.diff(np.r_[start, len(key)]); a = l[o][start]; b = l[o][np.minimum(start + 1, len(key) - 1)]
        return np.stack([key[start] // N, key[start] % N], 1), (count != 2) | (a != b)
    def quadric(q, i, plane, w):
        m = plane[:, :, None] * plane[:, None, :] * w[:, None, None]; np.add.at(q, i, m)
    f, area = fields(t); Q = np.zeros((N, 4, 4)); W = np.zeros(N); p = np.c_[f, -(f * v[t[:, 0]]).sum(1)]
    for k in range(3): quadric(Q, t[:, k], p, area); np.add.at(W, t[:, k], area)
    e, line = sided(t, label); d = v[e[line, 1]] - v[e[line, 0]]; long = np.linalg.norm(d, axis=1); L = np.zeros((N, 4, 4)); LW = np.zeros(N)
    for k in range(2):  # two planes along each line, across one another
        i = e[line, k]; u = d / np.maximum(long, 1e-12)[:, None]; a = np.cross(u, n[i]); a /= np.maximum(np.linalg.norm(a, axis=1, keepdims=True), 1e-12)
        for w in (a, np.cross(a, u)): quadric(L, i, np.c_[w, -(w * v[i]).sum(1)], long)
        np.add.at(LW, i, long)
    for _ in range(passes):
        e, line = sided(t, label); ends = np.zeros(N, int); np.add.at(ends, e[line].ravel(), 1)
        h = np.vstack([e, e[:, ::-1]]); on = np.r_[line, line]; a, b = h.T  # a goes to b
        ok = (ends[a] == 0) | (ends[a] == 2) & on
        ok &= np.linalg.norm(v[a] - v[b], axis=1) < far; h, on = h[ok], on[ok]; a, b = h.T; x = np.c_[v[b], np.ones(len(b))]
        cost = np.einsum('ij,ijk,ik->i', x, Q[a], x) / np.maximum(W[a], 1e-12) + (bend * np.linalg.norm(n[a] - n[b], axis=1)) ** 2 * .25
        cost += np.where(on, np.einsum('ij,ijk,ik->i', x, L[a], x) / np.maximum(LW[a], 1e-12) * 2, 0); ok = cost < near * near; a, b, cost = a[ok], b[ok], cost[ok]
        if len(a) == 0: break
        o = np.lexsort((np.linalg.norm(v[a] - v[b], axis=1), cost)); a, b, cost = a[o], b[o], cost[o]; A = coo_matrix((np.ones(2 * len(e)), (np.r_[e[:, 0], e[:, 1]], np.r_[e[:, 1], e[:, 0]])), (N, N)).tocsr()
        done = False; tried = np.zeros(len(a), bool); gone = np.zeros(N, bool); shut = np.zeros(N, bool); to = np.arange(N)
        for _ in range(3):  # what a check has turned down lets the next best of the same point have a try
            left = ~tried & ~shut[a]
            i = np.flatnonzero(left); u, first = np.unique(a[i], return_index=True); i = i[first]
            if len(i) == 0: break
            pick = np.full(N, np.inf); pick[a[i]] = cost[i] + rng.random(len(i)) * 1e-9 + near * near * 1e-3 * rng.random(len(i)); lo = np.full(N, np.inf); np.minimum.at(lo, e[:, 0], pick[e[:, 1]]); np.minimum.at(lo, e[:, 1], pick[e[:, 0]])
            i = i[pick[a[i]] < lo[a[i]]]; tried[i] = True; both = np.asarray(A[a[i]].multiply(A[b[i]]).sum(1)).ravel(); half = np.zeros(N, bool)
            sides = coo_matrix((np.ones(3 * len(t)), (t.ravel(), np.repeat(np.arange(len(t)), 3))), (N, len(t))).tocsr(); share = np.asarray(sides[a[i]].multiply(sides[b[i]]).sum(1)).ravel(); i = i[both == share]
            want = np.arange(N); want[a[i]] = b[i]; new = want[t]; moved = (new != t).any(1); dead = (new[:, 0] == new[:, 1]) | (new[:, 1] == new[:, 2]) | (new[:, 2] == new[:, 0]); g, s = fields(new); longest = np.max([np.linalg.norm(v[new[:, k]] - v[new[:, k - 1]], axis=1) for k in range(3)], 0)
            bad = moved & ~dead & (((g * f).sum(1) < .86) | (2 * s < longest * longest * .012) & (s < area * .9)); no = np.zeros(N, bool); no[t[bad].ravel()] = True; i = i[~no[a[i]]]
            if len(i) == 0: continue
            np.add.at(Q, b[i], Q[a[i]]); np.add.at(W, b[i], W[a[i]]); c = ends[a[i]] == 2; np.add.at(L, b[i][c], L[a[i][c]]); np.add.at(LW, b[i][c], LW[a[i][c]])
            to[a[i]] = b[i]; ring = np.isin(t, a[i]).any(1); shut[t[ring].ravel()] = True; done = True
        if not done: break
        t = to[t]; keep = (t[:, 0] != t[:, 1]) & (t[:, 1] != t[:, 2]) & (t[:, 2] != t[:, 0]); t, label = t[keep], label[keep]; f, area = fields(t)
    u, i = np.unique(t, return_inverse=True); return v[u], i.reshape(-1, 3), label
