"""Generates build/pcdash.ico and build/version_info.txt for PyInstaller."""
import os

from pcdash.config import APP_VERSION
from pcdash.icon import save_ico

os.makedirs("build", exist_ok=True)
save_ico(os.path.join("build", "pcdash.ico"))
v = tuple(int(x) for x in APP_VERSION.split(".")) + (0,)
with open(os.path.join("build", "version_info.txt"), "w", encoding="utf-8") as f:
    f.write(f"""VSVersionInfo(
  ffi=FixedFileInfo(filevers={v}, prodvers={v}, mask=0x3f, flags=0x0, OS=0x40004, fileType=0x1, subtype=0x0),
  kids=[
    StringFileInfo([StringTable('040904B0', [
      StringStruct('CompanyName', 'SideDeck Hub'),
      StringStruct('FileDescription', 'SideDeck Hub'),
      StringStruct('FileVersion', '{APP_VERSION}'),
      StringStruct('InternalName', 'SideDeck Hub'),
      StringStruct('OriginalFilename', 'SideDeck_Hub.exe'),
      StringStruct('ProductName', 'SideDeck Hub'),
      StringStruct('ProductVersion', '{APP_VERSION}')])]),
    VarFileInfo([VarStruct('Translation', [1033, 1200])])
  ]
)
""")
print("ok", APP_VERSION)
