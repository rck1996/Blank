"""Says how much of the processor the home screen takes while it scrolls, with widgets, on a whole screen.

    pip install pywinauto psutil
    python desktop/tests/scroll.py <Blank.Desktop.exe> [name of the measure]

It uses a profile of its own.
"""
import json, os, pathlib, subprocess, sys, tempfile, time

import psutil
from pywinauto import Desktop

WIDGETS = {
    "youtube": {"name": "YouTube", "interval": 900, "host": "www.youtube.com", "settings": {"channels": "@NASA"}},
    "news": {"name": "Noticias", "interval": 900, "host": "*", "settings": {"sites": "blog.python.org\nblog.mozilla.org"}},
    "indicators": {"name": "Dólar y UF", "interval": 3600, "host": "mindicador.cl"},
    "github": {"name": "GitHub", "interval": 600, "host": "api.github.com", "settings": {"repos": "microsoft/terminal"}},
    "notes": {"name": "Notas", "interval": 0},
}
profile = pathlib.Path(tempfile.mkdtemp(prefix="blank-"))
(profile / "settings.json").write_text(json.dumps({"Maximized": True}), "utf-8")
(profile / "widgets.json").write_text(json.dumps({"widgets_v2": WIDGETS, "widgets_order": list(WIDGETS)}), "utf-8")
app = subprocess.Popen([sys.argv[1]], env=dict(os.environ, BLANK_PROFILE=str(profile)))
time.sleep(30)
window = Desktop(backend="uia").windows(process=app.pid)[0]
scroll = next(pane.iface_scroll for pane in window.descendants(control_type="Pane") if pane.element_info.element.GetCurrentPattern(10004))
process = psutil.Process(app.pid)


def used():
    times = process.cpu_times()
    return times.user + times.system


def measure(step):
    before, started, count = used(), time.time(), 0
    while time.time() - started < 8:
        step(count)
        count += 1
        time.sleep(1 / 60)
    return (used() - before) / (time.time() - started) * 100, count


still, _ = measure(lambda count: None)
moving, steps = measure(lambda count: scroll.SetScrollPercent(-1, abs(count % 200 - 100)))
box = window.rectangle()
name = sys.argv[2] if len(sys.argv) > 2 else "home"
print(f"::notice::scroll, {name}: {still:.0f} % of a core still, {moving:.0f} % while scrolling, {steps} steps, {box.width()}x{box.height()}")
process.kill()
