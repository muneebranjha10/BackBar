import re,sys,subprocess
from xml.etree import ElementTree as ET
from pathlib import Path
nodes = ET.parse('ui.xml').findall('.//node')
label='Swipe down on the right'
def bounds(e):
    return [int(x) for x in re.findall(r'\d+',e.get('bounds'))]
row = next(e for e in nodes if label in (e.get('text') or '') or label in (e.get('content-desc') or ''))
x,y,u,v=bounds(row)
toggle=next(e for e in nodes if e.get('checkable')=='true' and y<=sum(bounds(e)[1::2])/2<=v)
old=Path('checked.txt')
if old.exists():
    assert old.read_text()!=toggle.get('checked'), 'Right swipe toggle did not persist'
    print('Right swipe setting survived restart')
else:
    old.write_text(toggle.get('checked'))
    x,y,u,v=bounds(toggle)
    subprocess.check_call(['adb','shell','input','tap',str((x+u)//2),str((y+v)//2)])
