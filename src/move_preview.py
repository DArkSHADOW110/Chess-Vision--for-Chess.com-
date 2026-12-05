"""Draw a clearly marked move in the same orientation as the captured board."""
import math
import chess
from PIL import Image, ImageDraw, ImageFont


def render_preview(image, move=None, orientation="white"):
    padding, cell = 20, 40
    preview = Image.new("RGB", (360,360), "#101722")
    preview.paste(image.convert("RGB").resize((320,320), Image.Resampling.LANCZOS), (padding,padding))
    draw = ImageDraw.Draw(preview)
    try:
        font = ImageFont.truetype("C:/Windows/Fonts/segoeui.ttf", 13)
    except OSError:
        font = ImageFont.load_default()
    files = "abcdefgh" if orientation == "white" else "hgfedcba"
    ranks = "87654321" if orientation == "white" else "12345678"
    for i in range(8):
        draw.text((padding+i*cell+16,341), files[i], fill="#dde7f3", font=font)
        draw.text((5,padding+i*cell+11), ranks[i], fill="#dde7f3", font=font)
    if move:
        def box(square):
            file, rank = chess.square_file(square), chess.square_rank(square)
            col,row = (file,7-rank) if orientation == "white" else (7-file,rank)
            x,y=padding+col*cell,padding+row*cell
            return (x+2,y+2,x+cell-3,y+cell-3)
        source, target=box(move.from_square),box(move.to_square)
        draw.rectangle(source, outline="#ffc857", width=4)
        draw.rectangle(target, outline="#29efff", width=4)
        start=((source[0]+source[2])/2,(source[1]+source[3])/2)
        end=((target[0]+target[2])/2,(target[1]+target[3])/2)
        draw.line((start,end),fill="#101722",width=10)
        draw.line((start,end),fill="#29efff",width=5)
        angle=math.atan2(end[1]-start[1],end[0]-start[0])
        draw.polygon([end,(end[0]-16*math.cos(angle-.5),end[1]-16*math.sin(angle-.5)),(end[0]-16*math.cos(angle+.5),end[1]-16*math.sin(angle+.5))],fill="#29efff")
        draw.ellipse((start[0]-4,start[1]-4,start[0]+4,start[1]+4),fill="#ffc857")
    return preview
