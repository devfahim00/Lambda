import itertools

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageOps, ImageFilter

# ---------- sheet geometry (PDF-er point unit, A4 = 595.28 x 841.89) ----------
PW, PH = 595.28, 841.89
SC = 3.0                      # 1 pt = 3 px (crop kora full sheet-er resolution)
CW, CH = int(PW * SC), int(PH * SC)

FILL_T = 0.5                  # bubble-er koto % ink hole "filled"
R_IN = 11                     # bubble sample radius (px, crop kora sheet-e)
SHIFT = 4                     # ashe-pashe koto px porjonto dekhbe
GREEN, RED, ORANGE = (0, 200, 0), (255, 0, 0), (255, 150, 0)   # RGB

# 4 kone-r mark-er kendro (pt). PDF-e 12pt square, kinara theke 16pt bhitore
CORNERS = [(22.0, 22.0), (PW - 22.0, 22.0), (PW - 22.0, PH - 22.0), (22.0, PH - 22.0)]  # TL TR BR BL
CORNER_SIZE = 12.0

# side mark (bubble-er pashe-r ayotakar mark) -- refine-er jonno
SIDE_X = (31.2, 559.2)
SIDE_Y = [396.9 + 17.389 * i for i in range(20)]

# answer bubble (pt)
ANS_X = [(68.67, 86.27, 103.87, 121.47), (174.26, 191.69, 209.11, 226.53),
         (279.33, 296.23, 313.12, 330.02), (381.76, 399.01, 416.26, 433.50),
         (486.30, 503.72, 521.15, 538.57)]
ANS_Y0, ANS_Y1 = 396.85, 727.31      # prothom / shesh row
# roll / registration: (x prothom col, x shesh col, y digit0, y digit9, koyta column)
ROLL = (345.86, 451.98, 187.67, 345.63, 7)
REG = (478.91, 568.67, 185.02, 343.98, 6)


def P(x, y):                 # pt -> crop kora image-er pixel
    return int(round(x * SC)), int(round(y * SC))


# ---------- blob / mark detection ----------
def find_blobs(mask):
    n, _, st, cen = cv2.connectedComponentsWithStats(mask.astype(np.uint8), connectivity=4)
    out = []
    for i in range(1, n):
        bw, bh, area = st[i, cv2.CC_STAT_WIDTH], st[i, cv2.CC_STAT_HEIGHT], st[i, cv2.CC_STAT_AREA]
        if 20 <= area <= 3000 and 0.7 < bw / bh < 1.43 and area / (bw * bh) > 0.8:
            out.append((cen[i][0], cen[i][1], int(area)))
    return out


def color_mask(img, mode, blur, t=0.62):
    a = np.array(img).astype(int)
    if mode == "red":
        R, G, B = a[:, :, 0], a[:, :, 1], a[:, :, 2]
        return (R > 110) & ((R - G) > 65) & ((R - B) > 35)
    g = img.convert("L")
    bg = np.array(g.filter(ImageFilter.BoxBlur(blur))).astype(float) + 1
    return (np.array(g).astype(float) / bg) < t         # local alo-er cheye gaorho


def pick_quad(c, w, h):
    # sob solid-square-er moddhe theke 4 ta khuje ber koro, jara sheet-er 4 kone (aspect + size milse)
    c = sorted(c, key=lambda t: -t[2])[:28]
    want = (CORNERS[1][0] - CORNERS[0][0]) / (CORNERS[3][1] - CORNERS[0][1])   # ~0.69
    best, best_area = None, 0
    for q in itertools.combinations(c, 4):
        sz = [t[2] for t in q]
        if max(sz) > 2.2 * min(sz):
            continue
        cx = sum(t[0] for t in q) / 4
        cy = sum(t[1] for t in q) / 4
        q = sorted(q, key=lambda t: np.arctan2(t[1] - cy, t[0] - cx))   # ghoriw dik
        p = [(t[0], t[1]) for t in q]
        d = [np.hypot(p[i][0] - p[(i + 1) % 4][0], p[i][1] - p[(i + 1) % 4][1]) for i in range(4)]
        a, b = (d[0] + d[2]) / 2, (d[1] + d[3]) / 2
        if min(a, b) < 0.1 * w:
            continue
        r = min(a, b) / max(a, b)
        if abs(r - want) > 0.2 * want:
            continue
        if max(d[0], d[2]) > 1.5 * min(d[0], d[2]) or max(d[1], d[3]) > 1.5 * min(d[1], d[3]):
            continue
        area = 0.5 * abs(sum(p[i][0] * p[(i + 1) % 4][1] - p[(i + 1) % 4][0] * p[i][1] for i in range(4)))
        if area > best_area:
            best, best_area = p, area
    return best


def solve(pairs):
    # (photo (u,v), crop (x,y)) jora theke perspective coefficient (PIL format)
    A, B = [], []
    for (u, v), (x, y) in pairs:
        A.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); B.append(u)
        A.append([0, 0, 0, x, y, 1, -v * x, -v * y]); B.append(v)
    return np.linalg.lstsq(np.array(A, float), np.array(B, float), rcond=None)[0]


def apply(co, x, y):
    d = co[6] * x + co[7] * y + 1
    return ((co[0] * x + co[1] * y + co[2]) / d, (co[3] * x + co[4] * y + co[5]) / d)


def warp(img, co):
    return img.transform((CW, CH), Image.PERSPECTIVE, tuple(co), Image.BICUBIC)


def side_hits(wp, mode, t=0.62):
    # crop kora sheet-e 40 ta side mark thik jayga-y ache kina; (hit sonkha, khuje paoa kendro)
    m = color_mask(wp, mode, 60, t)
    found = []
    hw, hh = 5.4 * SC, 3.7 * SC
    for sx in SIDE_X:
        for sy in SIDE_Y:
            cx, cy = P(sx, sy)
            win = m[cy - int(8 * SC):cy + int(8 * SC), cx - int(10 * SC):cx + int(10 * SC)]
            if win.shape[0] < 5:
                continue
            core = m[int(cy - hh * .6):int(cy + hh * .6) + 1, int(cx - hw * .6):int(cx + hw * .6) + 1]
            if core.size and core.mean() > 0.7:
                ys, xs = np.nonzero(win)
                ox, oy = cx - int(10 * SC), cy - int(8 * SC)
                found.append(((xs.mean() + ox, ys.mean() + oy), (cx, cy)))
    return found


def find_sheet(img):
    # return: photo->crop coefficient, mode, threshold, corner jora
    sw = 900
    s = img.width / sw
    small = img.resize((sw, int(img.height / s)))
    w, h = small.size
    for mode, t in (("red", 0.62), ("dark", 0.62), ("dark", 0.70), ("dark", 0.75), ("dark", 0.80), ("dark", 0.85)):
        m = color_mask(small, mode, 15 if t > 0.62 else 25, t)      # halka print-e choto blur
        c = find_blobs(m)
        if len(c) < 4:
            continue
        q = pick_quad(c, w, h)
        if q is None:
            continue
        q = [(x * s, y * s) for x, y in q]
        best = None
        for rot in range(4):          # sheet ulta/ saide thakleo ekta rotation-e side mark mile jabe
            pr = [(q[(i + rot) % 4], CORNERS[i]) for i in range(4)]
            co = solve([(u, (x * SC, y * SC)) for u, (x, y) in pr])
            n = len(side_hits(warp(img, co), mode, t))
            if best is None or n > best[0]:
                best = (n, co, rot)
        n, co, rot = best
        if n < 10:
            continue
        return co, mode, t, [(q[(i + rot) % 4], CORNERS[i]) for i in range(4)]
    raise ValueError("4 kone-r mark pai nai. Pura sheet (4 kone shoho) shoja kore, alo bhalo kore abar photo nao.")


def refine(img, co, mode, t, cpairs):
    # 4 kone + 40 ta side mark diye abar fit -- kagoj boka/ lens-er bhul kombe
    for _ in range(2):
        wp = warp(img, co)
        hits = side_hits(wp, mode, t)
        if len(hits) < 16:
            break
        pairs = [(apply(co, x * 1.0, y * 1.0), (ex, ey)) for (x, y), (ex, ey) in hits]
        pairs += [(u, (x * SC, y * SC)) for u, (x, y) in cpairs] * 4     # 4 kone-r mark-er ojon beshi
        co = solve(pairs)
    return co


def ring_map(dark):
    # protiti pixel-e "ekhane gol ring-er kendro" score (OpenCV diye, tai phone-eo druto)
    def kernel(r):
        k = np.zeros((57, 57), np.float32)
        a = np.linspace(0, 2 * np.pi, 48, endpoint=False)
        np.add.at(k, (np.rint(28 + r * np.sin(a)).astype(int), np.rint(28 + r * np.cos(a)).astype(int)), 1.0 / 48)
        return k
    maps = [cv2.filter2D(dark, -1, kernel(r) - 0.5 * (kernel(r - 5) + kernel(r + 5))) for r in (18, 20, 22)]
    return np.maximum.reduce(maps)


def ring_offset(score, cx, cy, S):
    x, y = int(round(cx)), int(round(cy))
    x, y = min(max(x, S), CW - S - 1), min(max(y, S), CH - S - 1)
    win = score[y - S:y + S + 1, x - S:x + S + 1]
    i, j = np.unravel_index(win.argmax(), win.shape)
    return win[i, j], x + j - S, y + i - S


def basis(p):
    x, y = p[:, 0] / CW - 0.5, p[:, 1] / CH - 0.5
    return np.stack([x ** i * y ** (n - i) for n in range(5) for i in range(n + 1)], 1)


def fit_bend(wp):
    # sob bubble-er ring theke kagoj-er baka bhab (smooth polynomial) ber koro
    g = wp.convert("L")
    bg = np.array(g.filter(ImageFilter.BoxBlur(30))).astype(float)
    dark = np.clip((bg - np.array(g.filter(ImageFilter.GaussianBlur(0.8))).astype(float)) / (bg + 1), 0, 0.3).astype(np.float32)
    score = ring_map(dark)
    pts = [(x, ANS_Y0 + (ANS_Y1 - ANS_Y0) * r / 19) for col in ANS_X for x in col for r in range(20)]
    for xa, xb, ya, yb, n in (ROLL, REG):
        pts += [(xa + (xb - xa) * c / (n - 1), ya + (yb - ya) * k / 9) for c in range(n) for k in range(10)]
    P0 = np.array([P(x, y) for x, y in pts], float)
    A = basis(P0)
    co = np.zeros((A.shape[1], 2))
    for S, tol in ((18, 7), (10, 4), (7, 3)):
        pred = P0 + A @ co
        res = [ring_offset(score, px, py, S) for px, py in pred]
        sc = np.array([r[0] for r in res])
        off = np.array([(r[1], r[2]) for r in res]) - P0
        use = sc > max(0.015, np.percentile(sc, 25))
        for _ in range(6):
            co = np.linalg.lstsq(A[use], off[use], rcond=None)[0]
            err = np.hypot(*(A @ co - off).T)
            use = (err < max(tol, np.percentile(err, 40))) & (sc > 0.015)
    def move(cx, cy):
        dx, dy = (basis(np.array([[cx, cy]], float)) @ co)[0]
        return int(round(cx + dx)), int(round(cy + dy))
    return move


def make_ink(wp, mode):
    a = np.array(wp).astype(int)
    if mode == "red":
        # dark ar lal-er cheye kalo/nil (lal print bad)
        return (a[:, :, 0] < 130) & ((a[:, :, 0] - a[:, :, 1]) < 30)
    g = wp.convert("L")
    bg = np.array(g.filter(ImageFilter.BoxBlur(80))).astype(float) + 1
    return (np.array(g).astype(float) / bg) < 0.5   # porichhonno kagoj-er theke onek kalo


def scan(image_path, key=""):
    img = ImageOps.exif_transpose(Image.open(image_path)).convert("RGB")
    img = img.resize((2000, int(img.height * 2000 / img.width)))
    co, mode, t, cpairs = find_sheet(img)
    co = refine(img, co, mode, t, cpairs)
    wp = warp(img, co)
    ink = make_ink(wp, mode)
    move = fit_bend(wp)

    yy, xx = np.ogrid[-R_IN:R_IN + 1, -R_IN:R_IN + 1]
    circ = (xx * xx + yy * yy) <= R_IN * R_IN

    def ratio(cx, cy):
        # +-SHIFT px-er moddhe sobcheye beshi ink-wala jayga
        cx, cy = move(cx, cy)
        best = 0.0
        for dy in (-SHIFT, 0, SHIFT):
            for dx in (-SHIFT, 0, SHIFT):
                y, x = cy + dy, cx + dx
                if y - R_IN < 0 or x - R_IN < 0:
                    continue
                patch = ink[y - R_IN:y + R_IN + 1, x - R_IN:x + R_IN + 1]
                if patch.shape == circ.shape:
                    best = max(best, float(patch[circ].mean()))
        return best

    dbg = wp.copy()
    d = ImageDraw.Draw(dbg)

    def ring(cx, cy, col, r=19):
        cx, cy = move(cx, cy)
        d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=col, width=4)

    key = (key or "").upper()
    answers = []
    for q in range(100):
        cy = P(0, ANS_Y0 + (ANS_Y1 - ANS_Y0) * (q % 20) / 19)[1]
        xs = [P(x, 0)[0] for x in ANS_X[q // 20]]
        marked = ["ABCD"[i] for i, x in enumerate(xs) if ratio(x, cy) > FILL_T]
        answers.append(marked[0] if len(marked) == 1 else ("*" if marked else None))
        right = key[q] if q < len(key) and key[q] in ("A", "B", "C", "D") else None

        ok = len(marked) == 1 and right in (None, marked[0])
        for letter in marked:
            ring(xs["ABCD".index(letter)], cy, GREEN if ok else RED)
        if right and right not in marked:
            # bhul hole choto sobuj, blank hole komola
            ring(xs["ABCD".index(right)], cy, GREEN if marked else ORANGE, 12)

    def read_digits(cfg):
        xa, xb, ya, yb, n = cfg
        out = ""
        for c in range(n):
            cx = P(xa + (xb - xa) * c / (n - 1), 0)[0]
            ys = [P(0, ya + (yb - ya) * k / 9)[1] for k in range(10)]
            m = [k for k, cy in enumerate(ys) if ratio(cx, cy) > FILL_T]
            if len(m) == 1:
                out += str(m[0])
                ring(cx, ys[m[0]], GREEN)
            else:
                out += "?" if not m else "*"
        return out

    return {"answers": answers, "roll": read_digits(ROLL), "reg": read_digits(REG), "debug": dbg}


if __name__ == "__main__":
    # shudhu computer-e test: python omr_lambda.py photo.jpg [ABCD...]
    import sys
    result = scan(*sys.argv[1:3])
    result.pop("debug").save("debug.jpg", quality=90)
    print(result)
