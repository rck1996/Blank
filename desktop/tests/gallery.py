"""Takes the pictures of the README, with a profile of its own and public pages.

    pip install pywinauto pillow
    python desktop/tests/gallery.py <Blank.Desktop.exe> <folder for the pictures>
"""
import json, os, pathlib, subprocess, sys, tempfile, time

from PIL import Image, ImageDraw, ImageGrab
from pywinauto import Desktop, mouse

exe, folder = pathlib.Path(sys.argv[1]).resolve(), pathlib.Path(sys.argv[2])
folder.mkdir(parents=True, exist_ok=True)

SHORTCUTS = [("Wikipedia", "https://es.wikipedia.org/"), ("YouTube", "https://www.youtube.com/"),
             ("GitHub", "https://github.com/"), ("MDN", "https://developer.mozilla.org/es/")]
TABS = [("Figtree", "https://github.com/erikdkennedy/figtree"), ("Lucide", "https://lucide.dev/")]
WIDGETS = {
    "youtube": {"name": "YouTube", "interval": 900, "host": "www.youtube.com", "settings": {"channels": "@NASA"}},
    "news": {"name": "Noticias", "interval": 900, "host": "*", "settings": {"sites": "blog.python.org\nblog.mozilla.org"}},
    "indicators": {"name": "Dólar y UF", "interval": 3600, "host": "mindicador.cl"},
    "github": {"name": "GitHub", "interval": 600, "host": "api.github.com", "settings": {"repos": "microsoft/terminal"}},
    "notes": {"name": "Notas", "interval": 0},
}


def start(theme, *arguments):
    profile = pathlib.Path(tempfile.mkdtemp(prefix="blank-"))
    files = {
        "settings.json": {"Theme": theme, "Width": 1440, "Height": 960},
        "shortcuts.json": [{"Title": title, "Url": url} for title, url in SHORTCUTS],
        "widgets.json": {"widgets_v2": WIDGETS, "widgets_order": list(WIDGETS),
                         "ext:notes:text": "Ideas para el sábado:\nmercado, cine, llamar a mamá"},
        "session.json": {"Tabs": [{"Url": url, "Title": title} for title, url in TABS] if arguments else [], "Current": 0},
    }
    for name, value in files.items():
        (profile / name).write_text(json.dumps(value), "utf-8")
    return subprocess.Popen([exe, *arguments], env=dict(os.environ, BLANK_PROFILE=str(profile)))


def windows(app):
    return Desktop(backend="uia").windows(process=app.pid)


def press(app, name):
    limit = time.time() + 20
    while time.time() < limit:
        for window in windows(app):
            for item in window.descendants(control_type="Button"):
                if item.window_text() == name:
                    item.invoke()
                    return time.sleep(1)
        time.sleep(0.2)
    raise SystemExit(f"There is no button named {name}")


def fill(app):
    """Waits for the widgets, and asks again for the ones whose service did not answer."""
    mouse.move(coords=(5, 5))
    time.sleep(20)
    for _ in range(4):
        failed = [item for window in windows(app) for item in window.descendants(control_type="Button") if "Reintentar" in item.window_text()]
        if not failed:
            return
        for item in failed:
            item.invoke()
        time.sleep(15)


def picture(app, name):
    window = max(windows(app), key=lambda w: w.rectangle().width() * w.rectangle().height())
    box = window.rectangle()
    image = ImageGrab.grab((box.left, box.top, box.right, box.bottom)).convert("RGBA")
    # Leaves out what is behind the round corners.
    mask = Image.new("L", (image.width * 4, image.height * 4))
    ImageDraw.Draw(mask).rounded_rectangle((4, 4, mask.width - 5, mask.height - 5), 36, fill=255)
    image.putalpha(mask.resize(image.size, Image.LANCZOS))
    image.save(folder / f"{name}.png")


app = start("light")
fill(app)
picture(app, "inicio")
app.terminate()

app = start("light", "https://developer.mozilla.org/es/docs/Web/HTML")
time.sleep(12)
picture(app, "pagina")
app.terminate()

app = start("dark")
fill(app)
picture(app, "inicio-oscuro")
press(app, "Añadir widget")
time.sleep(2)
picture(app, "catalogo")
app.terminate()
