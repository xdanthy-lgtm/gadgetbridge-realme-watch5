from display_watch5 import render,iwf,iwf_pic,root
from PIL import Image,ImageOps
import json
assets=root.parent/'app/src/main/assets/watch5'
def img(key,w,h):
 pix=canvas.resize((w,h),Image.Resampling.LANCZOS).convert("RGBA")
 data=list(pix.get_flattened_data())
 block=iwf_pic.member_from_pixels_named(key,[data[i:i+w] for i in range(0,len(data),w)],False,133)
 check=iwf_pic.member_rows(key,block)
 assert len(check)==h and len(check[0])==w
 assert all(abs(a-b)<=7 for y,row in enumerate(check) for x,px in enumerate(row) for a,b in zip(data[y*w+x][:3],px[:3]))
 return key,block
layout=dict(version=1,clouddialversion=3,preview="preview_lz4.png",name="W5Demo",author="WatchLab",description="Landscape",deviceId="GTX10",bluetooth=False,disturb=False,battery=False,compress="LZ4",item=[],bkground="bg_lz4.png")
for i,src in enumerate([Image.open(assets/'landscape.jpg').crop((0,20,120,100)),render(390,450).crop((80,0,320,450)),Image.open(assets/'square.gif'),Image.open(assets/'star.webp')]):
 print(i,src.size)
 for crop in range(2):
  canvas=Image.new('RGB',(390,450),'black')
  im=(ImageOps.fit if crop else ImageOps.contain)(src.convert("RGBA"),canvas.size,Image.Resampling.LANCZOS)
  canvas.paste(im,((390-im.width)//2,(450-im.height)//2),im)
  members=[("iwf.json",json.dumps(layout,separators=(',',':')).encode()),("font.json",b'{"item":[]}'),img(layout['preview'],156,180),img(layout['bkground'],390,450)]
  raw=iwf.build(1,members)
  assert iwf.members(raw)==(1,members) and iwf.unpack_file(iwf.pack_file(raw))==raw
  (assets/f"card{i*2+crop}.iwf").write_bytes(raw)
  print(len(raw))
