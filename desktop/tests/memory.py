"""Says how much memory the app uses on its home screen, and where it goes.

    pip install psutil
    python desktop/tests/memory.py <Blank.Desktop.exe> [name of the measure]

The figures are private memory: what the Task Manager shows. It uses a profile of its own.
"""
import collections, ctypes, os, pathlib, subprocess, sys, tempfile, time
from ctypes import wintypes

import psutil


class Region(ctypes.Structure):
    _fields_ = [("base", ctypes.c_void_p), ("allocation", ctypes.c_void_p), ("first", wintypes.DWORD), ("partition", wintypes.WORD),
                ("size", ctypes.c_size_t), ("state", wintypes.DWORD), ("protect", wintypes.DWORD), ("type", wintypes.DWORD)]


class Page(ctypes.Structure):
    _fields_ = [("address", ctypes.c_void_p), ("flags", ctypes.c_size_t)]


kernel = ctypes.WinDLL("kernel32", use_last_error=True)
kernel.OpenProcess.restype = wintypes.HANDLE
kernel.VirtualQueryEx.argtypes = [wintypes.HANDLE, ctypes.c_void_p, ctypes.POINTER(Region), ctypes.c_size_t]
kernel.K32QueryWorkingSetEx.argtypes = [wintypes.HANDLE, ctypes.c_void_p, wintypes.DWORD]
KINDS = {0x20000: "private", 0x40000: "mapped", 0x1000000: "image"}


def look(pid):
    """Private megabytes in use, by kind of memory and by the size of each block."""
    process = kernel.OpenProcess(0x0410, False, pid)
    address, region, found, blocks = 0, Region(), collections.Counter(), collections.Counter()
    while kernel.VirtualQueryEx(process, address, ctypes.byref(region), ctypes.sizeof(region)):
        if region.state == 0x1000 and not region.protect & 0x101:
            count = region.size // 4096
            pages = (Page * count)()
            for index in range(count):
                pages[index].address = (region.base or 0) + index * 4096
            if kernel.K32QueryWorkingSetEx(process, pages, ctypes.sizeof(pages)):
                # Bit 0 says that the page is in memory, and bit 15 that other processes can share it.
                own = sum(1 for page in pages if page.flags & 1 and not page.flags & 0x8000) * 4096
                kind = KINDS.get(region.type, "other")
                found[kind] += own
                blocks[(region.allocation, kind)] += own
        address = (region.base or 0) + region.size
    kernel.CloseHandle(process)
    return found, blocks


app = subprocess.Popen([sys.argv[1]], env=dict(os.environ, BLANK_PROFILE=tempfile.mkdtemp(prefix="blank-")))
time.sleep(40)
found, blocks = look(app.pid)
engine = sum(look(child.pid)[0].total() for child in psutil.Process(app.pid).children(recursive=True))
mega = lambda size: f"{size / 1e6:.0f}"
name = sys.argv[2] if len(sys.argv) > 2 else "home"
print(f"::notice::memory, {name}: app {mega(found.total())} MB ({', '.join(f'{kind} {mega(size)}' for kind, size in found.most_common())}), engine {mega(engine)} MB")
print("largest blocks:", ", ".join(f"{kind} {mega(size)}" for (_, kind), size in blocks.most_common(12)))
psutil.Process(app.pid).kill()
