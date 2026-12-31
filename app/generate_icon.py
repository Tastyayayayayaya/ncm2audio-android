import math, os, struct, zlib

S = 192
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "res", "mipmap", "ic_launcher.png")

def clamp(v):
    return 0 if v < 0 else (255 if v > 255 else int(v))

def rounded_rect_alpha(x, y, w, h, r):
    # 到圆角矩形的覆盖度（简单抗锯齿）
    cx = min(max(x, r), w - r)
    cy = min(max(y, r), h - r)
    d = math.hypot(x - cx, y - cy)
    return max(0.0, min(1.0, r - d + 0.5))

def circle_alpha(x, y, cx, cy, r):
    d = math.hypot(x - cx, y - cy)
    return max(0.0, min(1.0, r - d + 0.5))

pixels = []
for y in range(S):
    row = bytearray()
    row.append(0)  # filter type 0
    for x in range(S):
        # 背景渐变
        t = (x + y) / (2.0 * S)
        bg = (int(30 + (13 - 30) * t), int(136 + (71 - 136) * t), int(229 + (161 - 229) * t))
        a_bg = rounded_rect_alpha(x + 0.5, y + 0.5, S, S, 40)

        r, g, b = bg

        # 白色圆
        ca = circle_alpha(x + 0.5, y + 0.5, S / 2, S / 2, 62)
        if ca > 0:
            r = r * (1 - ca) + 255 * ca
            g = g * (1 - ca) + 255 * ca
            b = b * (1 - ca) + 255 * ca

        # 圆心里的播放三角（深蓝）
        # 三角形顶点 (82,64),(82,128),(132,96)
        px, py = x + 0.5, y + 0.5
        if 82 <= px <= 132 and 64 <= py <= 128:
            x1, y1 = 82, 64
            x2, y2 = 82, 128
            x3, y3 = 132, 96
            d1 = (px - x1) * (y2 - y1) - (py - y1) * (x2 - x1)
            d2 = (px - x2) * (y3 - y2) - (py - y2) * (x3 - x2)
            d3 = (px - x3) * (y1 - y3) - (py - y3) * (x1 - x3)
            inside = (d1 >= 0 and d2 >= 0 and d3 >= 0) or (d1 <= 0 and d2 <= 0 and d3 <= 0)
            if inside:
                ta = 1.0
                r = r * (1 - ta) + 13 * ta
                g = g * (1 - ta) + 71 * ta
                b = b * (1 - ta) + 161 * ta

        alpha = int(round(255 * a_bg))
        row += bytes((clamp(r), clamp(g), clamp(b), alpha))
    pixels.append(bytes(row))

raw = b"".join(pixels)

def chunk(tag, data):
    return (struct.pack(">I", len(data)) + tag + data
            + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF))

png = b"\x89PNG\r\n\x1a\n"
png += chunk(b"IHDR", struct.pack(">IIBBBBB", S, S, 8, 6, 0, 0, 0))
png += chunk(b"IDAT", zlib.compress(raw, 9))
png += chunk(b"IEND", b"")

os.makedirs(os.path.dirname(OUT), exist_ok=True)
open(OUT, "wb").write(png)
print("wrote", OUT, len(png), "bytes")
