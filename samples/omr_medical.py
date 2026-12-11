import numpy as np
from PIL import Image, ImageDraw, ImageOps, ImageFilter

W, H = 1390, 870            # size between the two side mark columns
MX, MT, MB = 80, 620, 60    # margins (roll/reg are above)
FILL_T = 0.5
R_IN = 8
SHIFT = 6
BLOCKS = [(0.071, 0.171), (0.271, 0.370), (0.470, 0.566), (0.664, 0.762), (0.862, 0.961)]
ROLL = (0.596, 0.797, -0.633, -0.155, 7)
REG = (0.848, 1.018, -0.641, -0.160, 6)
GREEN, RED, ORANGE = (0, 200, 0), (255, 0, 0), (255, 150, 0)


def find_blobs(mask):
    h, w = mask.shape
    seen = np.zeros_like(mask)
    out = []
    for y, x in zip(*np.nonzero(mask)):
        if seen[y, x]:
            continue
        st = [(y, x)]
        seen[y, x] = True
        pts = []
        while st:
            cy, cx = st.pop()
            pts.append((cy, cx))
            for ny, nx in ((cy + 1, cx), (cy - 1, cx), (cy, cx + 1), (cy, cx - 1)):
                if 0 <= ny < h and 0 <= nx < w and mask[ny, nx] and not seen[ny, nx]:
                    seen[ny, nx] = True
                    st.append((ny, nx))
        if 25 <= len(pts) <= 1200:
            a = np.array(pts)
            bh = a[:, 0].max() - a[:, 0].min() + 1
            bw = a[:, 1].max() - a[:, 1].min() + 1
            if 0.6 < bw / bh < 1.7 and len(pts) / (bw * bh) > 0.7:
                out.append((a[:, 1].mean(), a[:, 0].mean()))
    return out


def two_lines(pts, w):
    tol = 0.008 * w
    cands = list(pts)
    res = []
    for _ in range(2):
        best = []
        for i, p in enumerate(cands):
            for q in cands[i + 1:]:
                dx, dy = q[0] - p[0], q[1] - p[1]
                if abs(dy) < 2 * abs(dx) or abs(dy) < 0.01 * w:
                    continue
                L = (dx * dx + dy * dy) ** 0.5
                inl = [r for r in cands if abs((r[0] - p[0]) * dy - (r[1] - p[1]) * dx) / L < tol]
                if len(inl) > len(best):
                    best = inl
        res.append(best)
        cands = [r for r in cands if r not in best]
    return res


def assign_rows(pts):
    pts = sorted(pts, key=lambda p: p[1])
    ys = np.array([p[1] for p in pts])
    d = np.diff(ys)
    s = float(np.median(d)) if len(d) else 1.0
    idx = [0]
    for dd in d:
        idx.append(idx[-1] + max(1, int(round(dd / s))))
    best_st, best_n = 0, -1
    for st in sorted(set(idx)):
        n = len({i for i in idx if st <= i <= st + 19})
        if n > best_n:
            best_st, best_n = st, n
    keep = {}
    for p, i in zip(pts, idx):
        if best_st <= i <= best_st + 19:
            r = i - best_st
            expect = ys[0] + i * s
            if r not in keep or abs(p[1] - expect) < abs(keep[r][1] - expect):
                keep[r] = p
    return keep


def candidates(small, mode):
    a = np.array(small).astype(int)
    h, w = a.shape[:2]
    if mode == "red":
        R, G, B = a[:, :, 0], a[:, :, 1], a[:, :, 2]
        mask = (R > 120) & ((R - G) > 75) & ((R - B) > 45)
    else:
        g = small.convert("L")
        bg = np.array(g.filter(ImageFilter.BoxBlur(20))).astype(float) + 1
        mask = (np.array(g).astype(float) / bg) < 0.72
    mask[:int(h * 0.40), :] = False
    return find_blobs(mask), w


def find_marks(img):
    s = img.width / 800
    small = img.resize((800, int(img.height / s)))
    for mode in ("red", "dark"):
        c, w = candidates(small, mode)
        if len(c) < 8:
            continue
        l1, l2 = two_lines(c, w)
        if len(l1) < 8 or len(l2) < 8:
            continue
        if np.mean([p[0] for p in l1]) > np.mean([p[0] for p in l2]):
            l1, l2 = l2, l1
        pairs = []
        for side, xdst in ((l1, MX), (l2, MX + W)):
            rows = assign_rows(side)
            if len(rows) < 12:
                raise ValueError("Mark kom pailam. Sheet shoja, alo bhalo kore abar photo nao.")
            for r, (x, y) in rows.items():
                pairs.append(((x * s, y * s), (xdst, MT + r / 19 * H)))
        return pairs, mode
    raise ValueError("Dui pashe-r mark column pai nai. Sheet shoja, alo bhalo kore abar photo nao.")


def warp(img, pairs):
    A, B = [], []
    for (u, v), (x, y) in pairs:
        A.append([x, y, 1, 0, 0, 0, -u * x, -u * y]); B.append(u)
        A.append([0, 0, 0, x, y, 1, -v * x, -v * y]); B.append(v)
    co = np.linalg.lstsq(np.array(A, float), np.array(B, float), rcond=None)[0]
    return img.transform((W + 2 * MX, MT + H + MB), Image.PERSPECTIVE, tuple(co), Image.BICUBIC)


def make_ink(wp, mode):
    a = np.array(wp).astype(int)
    if mode == "red":
        return (a[:, :, 0] < 130) & ((a[:, :, 0] - a[:, :, 1]) < 30)
    g = wp.convert("L")
    bg = np.array(g.filter(ImageFilter.BoxBlur(40))).astype(float) + 1
    return (np.array(g).astype(float) / bg) < 0.5


def scan(image_path, key=""):
    """key: 100 chars from the app, A-D or '-' (not set)."""
    img = ImageOps.exif_transpose(Image.open(image_path)).convert("RGB")
    img = img.resize((1400, int(img.height * 1400 / img.width)))
    pairs, mode = find_marks(img)
    wp = warp(img, pairs)
    ink = make_ink(wp, mode)
    yy, xx = np.ogrid[-R_IN:R_IN + 1, -R_IN:R_IN + 1]
    circ = (xx * xx + yy * yy) <= R_IN * R_IN

    def ratio(cx, cy):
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

    def ring(cx, cy, col, r=14, width=4):
        d.ellipse([cx - r, cy - r, cx + r, cy + r], outline=col, width=width)

    ans = []
    for q in range(100):
        xa, xd = BLOCKS[q // 20]
        cy = int(MT + (q % 20) / 19 * H)
        xs = [int(MX + (xa + (xd - xa) * k / 3) * W) for k in range(4)]
        marked = [k for k, cx in enumerate(xs) if ratio(cx, cy) > FILL_T]
        ch = "ABCD"[marked[0]] if len(marked) == 1 else ("-" if not marked else "*")
        ans.append(ch)
        right = key[q] if q < len(key) and key[q] in "ABCD" else None
        for k in marked:
            ring(xs[k], cy, GREEN if right is None or ch == right else RED)
        if right and ch != right:
            # wrong or multiple: small green on the right option, blank: orange
            ring(xs["ABCD".index(right)], cy, ORANGE if ch == "-" else GREEN, 10, 3)

    def read_digits(cfg):
        xa, xb, ya, yb, n = cfg
        out = ""
        for c in range(n):
            cx = int(MX + (xa + (xb - xa) * c / (n - 1)) * W)
            ys = [int(MT + (ya + (yb - ya) * i / 9) * H) for i in range(10)]
            m = [i for i, cy in enumerate(ys) if ratio(cx, cy) > FILL_T]
            if len(m) == 1:
                out += str(m[0])
                ring(cx, ys[m[0]], GREEN)
            else:
                out += "?" if not m else "*"
        return out

    return {"answers": ans, "roll": read_digits(ROLL), "reg": read_digits(REG), "debug_image": dbg}
