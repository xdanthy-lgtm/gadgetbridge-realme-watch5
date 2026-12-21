"""Synthetic codec check only. Does not write a watch face or send Bluetooth commands."""
from pathlib import Path
import sys
root=Path(__file__).resolve().parents[1]
sys.path[:0]=[str(root/'iwf')]
import iwf, iwf_pic
from PIL import Image,ImageDraw,ImageFont

def render(w,h):
 im=Image.new("RGB",(w,h),"#74bce1")
 d=ImageDraw.Draw(im)
 def pts(seq):return [(round(x*w/390),round(y*h/450)) for x,y in seq]
 d.ellipse(pts([(232,99),(316,183)]),fill="#ffdd76")
 d.polygon(pts([(0,290),(145,93),(220,204),(260,162),(390,281),(390,450),(0,450)]),fill="#354474")
 d.polygon(pts([(100,154),(145,93),(190,159),(154,144),(142,158),(128,147)]),fill="#ffffff")
 d.polygon(pts([(0,208),(177,286),(390,193),(390,450),(0,450)]),fill="#087566")
 d.polygon(pts([(0,314),(390,265),(390,450),(0,450)]),fill="#a0d9ab")
 d.polygon(pts([(233,281),(275,345),(184,450),(48,450),(241,342)]),fill="#f9de96")
 return im
for w,h,name in [(60,60,"icon"),(390,450,"background_lz4")]:
 im=render(w,h).convert("RGBA")
 data=list(im.get_flattened_data())
 blob=iwf_pic.member_from_pixels_named(name,[data[y*w:y*w+w] for y in range(h)],False,133)
 restored=iwf_pic.member_rows(name,blob)
 assert len(restored)==h and len(restored[0])==w
 assert all(abs(a-b)<=7 for y,row in enumerate(restored) for x,px in enumerate(row) for a,b in zip(data[y*w+x][:3],px[:3]))
 if w==390:
  block=iwf.build(1,[(name,blob)])
  assert iwf.unpack_file(iwf.pack_file(block))==block
 print(w,h,len(blob),"OK")

