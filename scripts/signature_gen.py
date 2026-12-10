#!/usr/bin/env python3
# Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.
"""
Designs the pencil signature "Made with <heart> by The Evilenor" as ONE unbroken pencil stroke.

The letters come from the Hershey "Script Simplex" single-stroke font (see NOTICE): a real cursive hand whose
glyphs are already centre-lines, which is exactly what a pencil follows. The font lifts the pen for the dot of the i,
the bar of the t and between words; here none of that is allowed to happen:

  * the dot of an i becomes a small ring drawn from the top of the stem and back down,
  * the bar of a t is drawn as a detour from the stem and back to it,
  * words, the heart and the two lines are joined by the pencil's own travelling line.

The app smooths the knots with a centripetal Catmull-Rom spline (see Signature.kt, which implements the same
spline) and replays them as a pencil writing on the drafting sheet.

    python scripts/signature_gen.py --preview signature.png      # look at it
    python scripts/signature_gen.py --kotlin app/src/main/java/com/evilenor/tuner/SignatureData.kt

Developer machine only (pip install Hershey-Fonts pillow). The app itself has no dependency and bundles no font.
Set HERSHEY_PATH to a folder holding the HersheyFonts package if it is not installed.
Units: font units (the ascender of the font is about 0.64 above the baseline); y points up.
"""
import math
import os
import sys

FONT = "scripts"
LINE_PITCH = 1.07      # baseline of line 2 below the baseline of line 1
UNDERLINE = 0.27       # the flourish runs this far under line 1
HEART_H = 0.62
RES = 1000             # knots are stored in 1/1000 of a font unit


def dist(a, b):
    return math.hypot(a[0] - b[0], a[1] - b[1])


def load_font():
    extra = os.environ.get("HERSHEY_PATH")
    if extra:
        sys.path.insert(0, extra)
    from HersheyFonts import HersheyFonts
    f = HersheyFonts()
    f.load_default_font(FONT)
    f.normalize_rendering(1.0)
    return f


def is_dot(s):
    xs = [p[0] for p in s]
    ys = [p[1] for p in s]
    return len(s) <= 6 and max(xs) - min(xs) < 0.08 and max(ys) - min(ys) < 0.08


def is_bar(s):
    return len(s) == 2 and abs(s[0][1] - s[1][1]) < 1e-6


def splice_dot(main, dot):
    """The dot of an i: from the highest point of the stem below it, up, round a small ring, and back down."""
    cx = sum(p[0] for p in dot) / len(dot)
    cy = sum(p[1] for p in dot) / len(dot)
    best = None
    for si, s in enumerate(main):
        for pi, p in enumerate(s):
            if p[1] < cy:
                d = dist(p, (cx, cy))
                if best is None or d < best[0]:
                    best = (d, si, pi)
    _, si, pi = best
    ax, ay = main[si][pi]
    r = 0.048
    ring = [(cx + r * math.cos(math.radians(-90 + 360 * k / 10)), cy + r * math.sin(math.radians(-90 + 360 * k / 10)))
            for k in range(11)]
    main[si][pi + 1:pi + 1] = ring + [(ax, ay)]


def splice_bar(main, bar):
    """The bar of a t: from where it crosses the stem, out to its ends and back to the stem."""
    xl, xr = sorted((bar[0][0], bar[1][0]))
    y = bar[0][1]
    best = None
    for si, s in enumerate(main):
        for pi in range(len(s) - 1):
            p, q = s[pi], s[pi + 1]
            if p[1] != q[1] and (p[1] - y) * (q[1] - y) <= 0:
                t = (y - p[1]) / (q[1] - p[1])
                x = p[0] + t * (q[0] - p[0])
                if xl - 0.12 <= x <= xr + 0.12:
                    c = abs(x - (xl + xr) / 2)
                    if best is None or c < best[0]:
                        best = (c, si, pi, (x, y))
    _, si, pi, hit = best
    out = [hit, (xl, y)]
    if xr > hit[0] + 0.03:
        out.append((xr, y))
    out.append(hit)
    main[si][pi + 1:pi + 1] = out


def build_line(f, text):
    st = [[(float(x), float(y)) for (x, y) in s] for s in f.strokes_for_text(text)]
    dots = [s for s in st if is_dot(s)]
    bars = [s for s in st if is_bar(s)]
    main = [list(s) for s in st if not is_dot(s) and not is_bar(s)]
    for b in bars:
        splice_bar(main, b)
    for d in dots:
        splice_dot(main, d)
    pts = []
    prev = None
    for s in main:
        if prev is None:
            pts.extend(s)
        else:
            pts.extend(join(prev, s))
        prev = s
    return pts


def nearest(p, poly):
    """Nearest point of a polyline to p: (distance, segment index, point)."""
    best = None
    for i in range(len(poly) - 1):
        a, b = poly[i], poly[i + 1]
        dx, dy = b[0] - a[0], b[1] - a[1]
        l2 = dx * dx + dy * dy
        t = 0.0 if l2 == 0 else max(0.0, min(1.0, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / l2))
        q = (a[0] + t * dx, a[1] + t * dy)
        d = dist(p, q)
        if best is None or d < best[0]:
            best = (d, i, q)
    return best


def length(path):
    return sum(dist(path[i], path[i + 1]) for i in range(len(path) - 1))


TOUCH = 0.06      # strokes that start or end this close to other ink are joined by retracing that ink
RETRACE = 0.8     # ... as long as the way back is no longer than this


def join(prev, s):
    """
    Points to add after `prev` (already drawn, the pencil is at its end) so that `s` follows without lifting.
    The font lifts the pen where a stroke ends on, or starts on, ink that belongs to a neighbouring stroke (the exit
    tail of one letter touching the bowl of the next). Instead of a straight line through the letters, the pencil
    walks back over ink that is already there: invisible, and exactly what a hand does.
    """
    a = prev[-1]
    cands = []
    # the next stroke starts on the ink of the previous one: walk back along the previous stroke to that spot
    d, i, q = nearest(s[0], prev)
    if d < TOUCH:
        path = list(reversed(prev[i + 1:-1])) + [q]
        if length([a] + path) <= RETRACE:
            cands.append((length([a] + path), path + list(s)))
    # the previous stroke ends on the ink of the next one: enter it there, walk back to its start, then draw it
    d, j, q = nearest(a, s)
    if d < TOUCH:
        path = [q] + list(reversed(s[:j + 1]))
        if length(path) <= RETRACE:
            cands.append((length(path), path + list(s[1:])))
    if cands:
        return min(cands, key=lambda c: c[0])[1]
    g = dist(a, s[0])
    out = []
    if g > 0.45:                           # a long travel (a space): give the spline help so it does not overshoot
        n = int(g / 0.3)
        for k in range(1, n):
            t = k / n
            out.append((a[0] + (s[0][0] - a[0]) * t, a[1] + (s[0][1] - a[1]) * t))
    return out + list(s)


def heart(tip, h):
    """A closed heart starting and ending at its bottom tip, drawn counter-clockwise."""
    out = []
    n = 26
    for i in range(n + 1):
        t = math.pi - 2 * math.pi * i / n
        x = 16 * math.sin(t) ** 3
        y = 13 * math.cos(t) - 5 * math.cos(2 * t) - 2 * math.cos(3 * t) - math.cos(4 * t)
        out.append((tip[0] + x / 16.0 * 0.5 * h, tip[1] + (y + 17.0) / 29.0 * h))
    return out


def build():
    f = load_font()
    l1 = build_line(f, "Made with")
    l2 = build_line(f, "by The Evilenor")
    base = min(p[1] for p in l1)
    left = min(p[0] for p in l2)
    l2 = [(x, y - LINE_PITCH) for x, y in l2]

    ex, ey = l1[-1]
    tip = (ex + 0.34, base)
    hp = heart(tip, HEART_H)
    pts = list(l1)
    pts.append((ex + 0.17, (ey + base) / 2))
    h0 = len(pts)
    pts.extend(hp)
    h1 = len(pts) - 1

    xr = tip[0] + 0.78
    yu = base - UNDERLINE
    y0 = l2[0][1]
    fl = [
        (tip[0] + 0.32, base - 0.01), (xr, base - 0.05), (xr + 0.13, base - 0.15), (xr + 0.03, yu + 0.01),
        (xr - 0.55, yu - 0.02), ((xr + left) / 2, yu - 0.015), (left + 1.0, yu), (left + 0.2, yu - 0.03),
        (left - 0.14, yu - 0.12), (left - 0.27, yu - 0.30), (left - 0.26, (yu + y0) / 2 - 0.08),
        (left - 0.18, y0 - 0.02), (left - 0.07, y0),
    ]
    f0 = len(pts)
    pts.extend(fl)
    l2start = len(pts)
    pts.extend(l2)

    out = []
    idx = {}
    for i, p in enumerate(pts):
        if out and dist(p, out[-1]) < 0.012:
            idx[i] = len(out) - 1
            continue
        idx[i] = len(out)
        out.append(p)
    minx = min(p[0] for p in out)
    miny = min(p[1] for p in out)
    out = [(x - minx, y - miny) for x, y in out]
    return out, idx[h0], idx[h1], idx[f0], idx[l2start]


def catmull(pts, step):
    """Centripetal Catmull-Rom through pts; returns (samples, index of the sample at each knot)."""
    n = len(pts)
    P = [pts[0]] + pts + [pts[-1]]
    P[0] = (2 * pts[0][0] - pts[1][0], 2 * pts[0][1] - pts[1][1])
    P[-1] = (2 * pts[-1][0] - pts[-2][0], 2 * pts[-1][1] - pts[-2][1])
    res, marks = [], []

    def tj(a, b):
        return max(1e-4, math.hypot(b[0] - a[0], b[1] - a[1]) ** 0.5)

    for i in range(1, n):
        p0, p1, p2, p3 = P[i - 1], P[i], P[i + 1], P[i + 2]
        t0 = 0.0
        t1 = t0 + tj(p0, p1)
        t2 = t1 + tj(p1, p2)
        t3 = t2 + tj(p2, p3)
        seg = math.hypot(p2[0] - p1[0], p2[1] - p1[1])
        m = max(2, int(math.ceil(seg / step)))
        marks.append(len(res))
        for s in range(m):
            t = t1 + (t2 - t1) * s / m

            def lerp(a, b, ta, tb):
                if tb == ta:
                    return a
                k = (t - ta) / (tb - ta)
                return (a[0] + (b[0] - a[0]) * k, a[1] + (b[1] - a[1]) * k)
            a1 = lerp(p0, p1, t0, t1)
            a2 = lerp(p1, p2, t1, t2)
            a3 = lerp(p2, p3, t2, t3)
            b1 = lerp(a1, a2, t0, t2)
            b2 = lerp(a2, a3, t1, t3)
            res.append(lerp(b1, b2, t1, t2))
    marks.append(len(res))
    res.append(pts[-1])
    return res, marks


def preview(path):
    from PIL import Image, ImageDraw
    pts, h0, h1, f0, l2 = build()
    poly, marks = catmull(pts, 0.01)
    W = max(p[0] for p in pts)
    H = max(p[1] for p in pts)
    s = 230.0
    im = Image.new("RGB", (int((W + 0.6) * s), int((H + 0.6) * s)), (255, 250, 244))
    d = ImageDraw.Draw(im)
    for gx in range(0, im.width, int(s * 0.18)):
        d.line([(gx, 0), (gx, im.height)], fill=(240, 226, 214), width=1)
    for gy in range(0, im.height, int(s * 0.18)):
        d.line([(0, gy), (im.width, gy)], fill=(240, 226, 214), width=1)

    def T(p):
        return ((p[0] + 0.3) * s, (H - p[1] + 0.3) * s)
    hp = poly[marks[h0]:marks[h1] + 1]
    d.polygon([T(p) for p in hp], fill=(255, 94, 126))
    d.line([T(p) for p in poly], fill=(43, 34, 51), width=5, joint="curve")
    im.save(path)
    longest = max(dist(poly[i], poly[i + 1]) for i in range(len(poly) - 1))
    print("knots", len(pts), "samples", len(poly), "size", round(W, 2), "x", round(H, 2), "longest step", round(longest, 4))


def kotlin(path):
    pts, h0, h1, f0, l2 = build()
    W = max(p[0] for p in pts)
    H = max(p[1] for p in pts)
    body = ";".join("%d,%d" % (round(x * RES), round(y * RES)) for x, y in pts)
    chunks = [body[i:i + 100] for i in range(0, len(body), 100)]
    lines = [
        "// Copyright (c) 2026 Evilenor. All rights reserved. See LICENSE.",
        "// GENERATED by scripts/signature_gen.py from the Hershey Script Simplex font (see NOTICE). Do not edit by hand.",
        "package com.evilenor.tuner",
        "",
        "/** The knots of the pencil signature, in 1/%d of a font unit, y pointing up: \"x,y;x,y;...\". */" % RES,
        "internal object SignatureData {",
        "    const val RES = %d" % RES,
        "    const val WIDTH = %d" % round(W * RES),
        "    const val HEIGHT = %d" % round(H * RES),
        "    /** Knot indices: the heart starts at HEART_FROM and ends at HEART_TO; the flourish runs from HEART_TO to LINE2. */",
        "    const val HEART_FROM = %d" % h0,
        "    const val HEART_TO = %d" % h1,
        "    const val LINE2 = %d" % l2,
        "    const val KNOTS =",
    ]
    for i, c in enumerate(chunks):
        lines.append('        "%s"%s' % (c, " +" if i < len(chunks) - 1 else ""))
    lines.append("}")
    with open(path, "w", encoding="utf-8", newline="\n") as fh:
        fh.write("\n".join(lines) + "\n")
    print("wrote", path, "knots", len(pts), "heart", h0, h1, "line2", l2)


if __name__ == "__main__":
    a = sys.argv[1:]
    if len(a) >= 2 and a[0] == "--kotlin":
        kotlin(a[1])
    elif len(a) >= 2 and a[0] == "--preview":
        preview(a[1])
    else:
        print(__doc__)
