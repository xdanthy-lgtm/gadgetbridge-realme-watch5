"""Generate the fixed synthetic watch image. No local media inputs."""
from display_watch5 import render,iwf,iwf_pic,root
import json
def img(key,w,h):
    pix=render(w,h).convert("RGBA")
    data=list(pix.get_flattened_data())
    block=iwf_pic.member_from_pixels_named(key,[data[i:i+w] for i in range(0,len(data),w)],False,133)
    check=iwf_pic.member_rows(key,block)
    assert len(check)==h and len(check[0])==w
    return key,block
layout=dict(version=1,clouddialversion=3,preview="preview_lz4.png",name="W5Demo",author="WatchLab",
            description="Landscape",deviceId="GTX10",bluetooth=False,disturb=False,battery=False,
            compress="LZ4",item=[],bkground="bg_lz4.png")
members=[("iwf.json",json.dumps(layout,separators=(',',':')).encode()),("font.json",b'{"item":[]}'),
         img(layout['preview'],156,180),img(layout['bkground'],390,450)]
raw=iwf.build(1,members)
assert iwf.members(raw)==(1,members)
packed=iwf.pack_file(raw)
assert iwf.unpack_file(packed)==raw
(root.parent/'app/src/main/assets/watch5/demo.iwf').write_bytes(raw)
print("GTX10 synthetic",len(raw),len(packed))
# The Android notification displays the preview from this exact IWF, decoded without a media URI.
preview=layout["preview"]
iwf_pic.save_png(root.parent/'app/src/main/assets/watch5/demo.png',
                 iwf_pic.member_rows(preview,dict(members)[preview]),False)
