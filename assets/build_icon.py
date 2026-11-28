"""Render the AZ shield app icon at multiple Windows shell sizes."""
import argparse
from pathlib import Path

from PIL import Image, ImageDraw

parser = argparse.ArgumentParser()
parser.add_argument("destination", type=Path)
destination = parser.parse_args().destination
destination.parent.mkdir(parents=True, exist_ok=True)
canvas = Image.new("RGBA", (432, 432))
draw = ImageDraw.Draw(canvas)
draw.rounded_rectangle((0, 0, 431, 431), radius=96, fill="#151A1B")
shield = [(54, 17), (83, 29), (83, 52), (81, 64), (75, 75), (66, 85),
          (54, 92), (42, 85), (33, 75), (27, 64), (25, 52), (25, 29)]
pts = [(4*x, 4*y) for x, y in shield]
draw.polygon(pts, fill="#28302E")
draw.line(pts + pts[:1], fill="#B7F34C", width=16, joint="curve")

def polygon(coords, color):
    draw.polygon([(4*x, 4*y) for x, y in coords], fill=color)

polygon([(54, 32), (72, 71), (64, 71), (60, 62), (48, 62), (44, 71), (36, 71)], "#B7F34C")
polygon([(54, 47), (50, 56), (58, 56)], "#28302E")
if destination.suffix.lower() == ".ico":
    canvas.save(destination, sizes=[(n, n) for n in (16, 24, 32, 48, 64, 128, 256)])
else:
    canvas.save(destination)
