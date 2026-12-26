"""Branding for the standalone 230 resource table and manifest."""
import struct

DESCRIPTION = "Fully offline Liquid Glass tabs · Created by s23_hype"
PATHS = {'res/E4.xml':'res/L4.xml','res/av.xml':'res/R4.xml',
         'res/uU.png':'res/F4.xml','res/eo.xml':'res/M4.xml'}

def once(data,old,new):
    assert len(old)==len(new) and data.count(old)==1,old
    return data.replace(old,new)

def table(data):
    original='LiquidTab：完全离线的液态玻璃底栏模块。'
    def entry(s):
        raw=s.encode()
        return bytes([len(s),len(raw)])+raw+b'\0'
    old=entry(original)
    data=once(data,old,entry(DESCRIPTION).ljust(len(old),b'\0'))
    for old,new in PATHS.items():
        data=once(data,old.encode(),new.encode())
    return data

def manifest(data):
    data=once(data,'3.0.2'.encode('utf-16le'),'3.0.9'.encode('utf-16le'))
    def code(n):return struct.pack('<HBBI',8,0,16,n)
    return once(data,code(230),code(233))

def patch(name,data,icon):
    if name=='AndroidManifest.xml':data=manifest(data)
    elif name=='resources.arsc':data=table(data)
    elif name in ('res/uU.png','res/eo.xml'):data=icon
    elif name in ('res/E4.xml','res/av.xml'):
        fg=struct.pack('<I',0x7f050014)
        mono=struct.pack('<I',0x7f050015)
        if data.count(mono)==2:data=data.replace(mono,fg,1)
        assert data.count(fg)==data.count(mono)==1
    return PATHS.get(name,name),data
