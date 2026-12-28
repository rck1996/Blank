"""Closes tabs in every way there is, and checks that the page of the next one is really on the screen.

    pip install pywinauto pillow
    python desktop/tests/tabs.py <Blank.Desktop.exe> <folder for the screenshots>

It uses a profile of its own.
"""
import http.server, json, os, pathlib, subprocess, sys, tempfile, threading, time, urllib.parse

from PIL import ImageGrab
from pywinauto import Desktop, keyboard, mouse

exe, shots = pathlib.Path(sys.argv[1]).resolve(), pathlib.Path(sys.argv[2])
shots.mkdir(parents=True, exist_ok=True)
COLORS = {"rojo": (200, 40, 40), "verde": (40, 160, 60), "azul": (40, 80, 200), "lila": (150, 60, 190), "ocre": (200, 150, 30)}


class Page(http.server.BaseHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        name = urllib.parse.urlparse(self.path).path.strip("/")
        self.send_response(200 if name in COLORS else 404)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.end_headers()
        if name in COLORS:
            self.wfile.write(f"<!doctype html><title>{name}</title><body style='background:rgb{COLORS[name]}'>".encode())


server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Page)
threading.Thread(target=server.serve_forever, daemon=True).start()
site = f"http://127.0.0.1:{server.server_port}/"
profile = pathlib.Path(tempfile.mkdtemp(prefix="blank-"))
failures = []


def launch():
    process = subprocess.Popen([exe], env=dict(os.environ, BLANK_PROFILE=str(profile)))
    for _ in range(100):
        if found := Desktop(backend="uia").windows(process=process.pid):
            time.sleep(3)
            return process, found[0]
        time.sleep(0.2)
    raise SystemExit("The window did not open")


def shown():
    """The color in the middle of the page."""
    box = window.rectangle()
    x, y = (box.left + box.right) // 2, (box.top + box.bottom) // 2 + 60
    return ImageGrab.grab((x, y, x + 1, y + 1)).convert("RGB").getpixel((0, 0))


def expect(what, name, seconds=8):
    started = time.time()
    while time.time() - started < seconds:
        if all(abs(a - b) < 12 for a, b in zip(shown(), COLORS[name])):
            print(f"ok   {what}: {name} in {time.time() - started:.1f} s", flush=True)
            return
        time.sleep(0.05)
    print(f"FAIL {what}: expected {name}, there is {shown()}, title {window.window_text()!r}", flush=True)
    failures.append(what)
    ImageGrab.grab().save(shots / f"tabs-fail-{len(failures)}.png")


def keys(text):
    keyboard.send_keys(text, pause=0.02)
    time.sleep(0.3)


def tab(name):
    return next(b for b in window.descendants(control_type="Button") if b.window_text() == name)


def close_with_button(name):
    face = tab(name)
    box = face.rectangle()
    mouse.move(coords=((box.left + box.right) // 2, (box.top + box.bottom) // 2))
    time.sleep(0.4)
    next(b for b in face.descendants(control_type="Button") if b.window_text() == "Cerrar pestaña").click_input()


def close_with_wheel(name):
    box = tab(name).rectangle()
    mouse.click(button="middle", coords=((box.left + box.right) // 2, (box.top + box.bottom) // 2))


def open_all():
    for index, name in enumerate(COLORS):
        if index:
            keys("^t")
        keys("^l" + site + name + "{ENTER}")
        expect("page opens", name)


def write_session(current):
    session = {"Tabs": [{"Url": site + name, "Title": name} for name in COLORS], "Current": current}
    (profile / "session.json").write_text(json.dumps(session), "utf-8")


def close_each_way(what):
    # The last of five is in front.
    keys("^w")
    expect(f"{what}, Ctrl W on the last", "lila")
    close_with_button("lila")
    expect(f"{what}, its button", "azul")
    keys("^1")
    expect(f"{what}, Ctrl 1", "rojo")
    close_with_wheel("rojo")
    expect(f"{what}, middle button on the first", "verde")
    close_with_button("azul")
    expect(f"{what}, closing another one", "verde")


write_session(0)
app, window = launch()
expect("restored", "rojo")
app.terminate()
(profile / "session.json").unlink()
app, window = launch()
open_all()
close_each_way("loaded tabs")
app.terminate()

write_session(4)
app, window = launch()
expect("restored", "ocre")
close_each_way("restored tabs")
app.terminate()

write_session(4)
app, window = launch()
expect("restored", "ocre")
for _ in range(3):
    keys("^w")
expect("three in a row", "verde")
app.terminate()

print(f"::{'error' if failures else 'notice'}::closing tabs: {len(failures)} failures {failures}")
sys.exit(bool(failures))
