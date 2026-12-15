"""Write the VT input of the unit tests' snapshot fixture with Kitty graphics images, as Codex sends
them: one in an earlier reply that has scrolled into history whole, and one on the screen. Each is 4
by 2 pixels of RGBA placed over 4 by 2 cells, red and blue, with a see-through pixel."""
import base64
import sys

ESC = "\x1b"


def image(number, rgba):
    data = base64.b64encode(bytes(rgba)).decode()
    return f"{ESC}_Ga=T,f=32,s=4,v=2,i={number},c=4,r=2,q=2;{data}{ESC}\\"


red = [255, 0, 0, 255] * 7 + [255, 0, 0, 0]
blue = [0, 0, 255, 255] * 7 + [0, 0, 255, 128]
out = ["an earlier reply\r\n", image(1, red), "\r\n\r\n"]
out += [f"line {n:02d}\r\n" for n in range(1, 41)]
out += ["the latest reply\r\n", image(2, blue), "\r\n\r\n$ the prompt"]
open(sys.argv[1], "wb").write("".join(out).encode())
