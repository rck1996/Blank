"""Drives the published app on Windows the way a person would, with real pages.

    pip install pywinauto pillow
    python desktop/tests/smoke.py <Blank.Desktop.exe> <folder for the screenshots> [text size of Windows, such as 1.55]

It uses its own profile, so it never touches yours.
"""
import functools, http.server, json, os, pathlib, subprocess, sys, tempfile, threading, time, urllib.request

from PIL import ImageGrab
import win32con, win32gui
from pywinauto import Desktop, keyboard, mouse

exe, shots = pathlib.Path(sys.argv[1]).resolve(), pathlib.Path(sys.argv[2])
scale = float(sys.argv[3]) if len(sys.argv) > 3 else 1
shots.mkdir(parents=True, exist_ok=True)
# Each run needs a name of its own, because Windows renames a download that is already there.
file = f"archivo-{int(scale * 100)}.bin"
slow = f"lento-{int(scale * 100)}.bin"
pages = pathlib.Path(__file__).parent / "pages"


class Quiet(http.server.SimpleHTTPRequestHandler):
    def log_message(self, *_):
        pass

    def do_GET(self):
        name = self.path.strip("/")
        if name not in (file, slow):
            return super().do_GET()
        pieces = 40 if name == file else 120
        # Slow enough to see the progress.
        self.send_response(200)
        self.send_header("Content-Type", "application/octet-stream")
        self.send_header("Content-Disposition", 'attachment; filename="' + name + '"')
        self.send_header("Content-Length", str(pieces * 50_000))
        self.end_headers()
        for _ in range(pieces):
            self.wfile.write(bytes(50_000))
            time.sleep(0.1)


server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), functools.partial(Quiet, directory=pages))
threading.Thread(target=server.serve_forever, daemon=True).start()
site = f"http://127.0.0.1:{server.server_port}/"
environment = dict(os.environ, BLANK_PROFILE=tempfile.mkdtemp(prefix="blank-"))
failures, timings = [], []


def wait(what, probe, seconds=20):
    """Waits for a condition. A failure is recorded with a screenshot, and the run goes on."""
    limit = time.time() + seconds
    while time.time() < limit:
        try:
            if value := probe():
                print("ok  ", what, flush=True)
                return value
        except Exception:
            pass
        time.sleep(0.1)
    print("FAIL", what, "| windows:", [w.window_text() for w in windows()], flush=True)
    failures.append(f"{what} {[w.window_text() for w in windows()]}")
    shot(f"fail-{len(failures)}")


def windows():
    return [w for w in Desktop(backend="uia").windows() if "blank." in w.window_text()]


def titled(text):
    return next((w for w in windows() if text in w.window_text()), None)


def control(name, kind=None):
    for window in Desktop(backend="uia").windows(process=app.pid):
        for item in window.descendants(control_type=kind) if kind else window.descendants():
            if item.window_text() == name and item.is_visible():
                return item


def named(name, kind):
    """A field is found by its name, because its text is what the person wrote."""
    for window in Desktop(backend="uia").windows(process=app.pid):
        for item in window.descendants(control_type=kind):
            if item.element_info.name == name or item.element_info.element.CurrentName == name:
                return item


def text(part):
    return next((item for window in Desktop(backend="uia").windows(process=app.pid)
                 for item in window.descendants(control_type="Text") if part in item.window_text()), None)


def control_with(part):
    return next((item for window in Desktop(backend="uia").windows(process=app.pid)
                 for item in window.descendants(control_type="Button") if part in item.window_text()), None)


def answers(url):
    try:
        return urllib.request.urlopen(url, timeout=10).status == 200
    except OSError:
        return False


def press(name):
    """Works for buttons that are scrolled out of sight too."""
    def find():
        return next((item for window in Desktop(backend="uia").windows(process=app.pid)
                     for item in window.descendants(control_type="Button") if item.window_text() == name), None)
    if item := wait(f"find {name}", find):
        item.invoke()
        time.sleep(0.6)


def click(name, kind="Button"):
    item = wait(f"find {name}", lambda: control(name, kind))
    if item:
        item.click_input()
        time.sleep(0.4)


def shot(name):
    time.sleep(0.5)
    ImageGrab.grab().save(shots / f"{name}.png")


def keys(text):
    keyboard.send_keys(text, with_spaces=True, pause=0.02)
    time.sleep(0.4)


def launch(*arguments):
    started = time.time()
    process = subprocess.Popen([exe, *arguments], env=environment)
    return process, started


app, started = launch()
wait("window opens", lambda: titled("blank."))
timings.append(f"window {time.time() - started:.2f} s")
time.sleep(3)
shot("01-home")

click("Añadir acceso directo")
wait("form opens", lambda: control("Guardar", "Button"))
keys("{ESC}")
wait("Esc closes the form", lambda: not control("Guardar", "Button"), 3)
click("Añadir acceso directo")
keys("Local{TAB}" + site + "{ENTER}")
wait("the new shortcut is on the home screen", lambda: control("Local", "Button") and not control("Guardar", "Button"), 5)
keys("^l")

keys(site)
shot("02-suggestions")
keys("{ENTER}")
wait("page loads and the ad request is blocked", lambda: titled("Prueba bloqueado"))
shot("03-page")

click("Guardar en favoritos")
wait("favorite is saved", lambda: control("Quitar de favoritos", "Button"))
click("Protección contra anuncios y rastreo")
wait("shield shows the blocked request", lambda: control("1", "Text"))
shot("04-shield")
keys("{ESC}")

window = titled("Prueba")
box = window.rectangle()
page = (int(box.left + 330 * scale), int(box.top + 230 * scale))
mouse.click(coords=page)
wait("link opens a tab that knows its opener", lambda: titled("Abierta con enlace"))
wait("tab strip appears", lambda: control("Prueba bloqueado", "Button"))
shot("05-tabs")

middle = ((box.left + box.right) // 2, (box.top + box.bottom) // 2)
mouse.click(coords=middle)
time.sleep(1.5)
screen = ImageGrab.grab().size
wait("page goes full screen", lambda: titled("Abierta").rectangle().width() >= screen[0] and not control("Menú", "Button"))
shot("06-fullscreen")
mouse.click(coords=(screen[0] // 2, screen[1] // 2))
wait("full screen ends", lambda: control("Menú", "Button"))
wait("window goes back to its size", lambda: titled("Abierta").rectangle().width() == box.width())

mouse.click(coords=middle)
time.sleep(1.5)
keys("{ESC}")
wait("Esc leaves full screen", lambda: control("Menú", "Button"))

keys("^t")
wait("Ctrl T works while the page has the keyboard", lambda: control("Inicio", "Button") and windows()[0].window_text() == "blank.")
shot("07-new-tab")
keys("^w")
wait("Ctrl W closes it", lambda: titled("Abierta"))
keys("^{TAB}")
wait("Ctrl Tab changes tab", lambda: titled("Prueba"))
keys("%{LEFT}")
wait("going back from the first page shows home", lambda: windows()[0].window_text() == "blank.")
keys("%{RIGHT}")
wait("going forward returns to the page", lambda: titled("Prueba"))

keys("^h")
wait("history lists both pages", lambda: (control("Prueba", "Button") or control("Prueba bloqueado", "Button")) and control("Abierta con enlace", "Button"))
shot("08-history")
keys("{ESC}")
click("Menú")
shot("09-menu")
click("Ajustes")
click("Oscuro")
shot("10-settings-dark")
keys("{ESC}")
shot("11-page-dark")
click("Menú")
click("blank.privacy")
shot("12-privacy-dark")
keys("{ESC}")

click("Menú")
click("Ajustes")
press("A los 2 minutos")
wait("the time before tabs sleep is saved", lambda: json.loads((pathlib.Path(environment["BLANK_PROFILE"]) / "settings.json").read_text("utf-8")).get("SleepMinutes") == 2, 5)
click("Ampliar")
wait("page size changes", lambda: control("110 %", "Text"))
keys("{ESC}")
shot("12-page-110")

keys("^l" + site + "privacy.html{ENTER}")
wait("third-party cookies are blocked", lambda: titled("Cookies bloqueadas"))
wait("the empty ad slot is hidden", lambda: titled("hueco oculto"), 3)
keys("^lhttp://example.com{ENTER}")
wait("an http address opens", lambda: titled("Example Domain"))
wait("over https", lambda: control("example.com", "Edit"), 3)

keys("^l" + site + file + "{ENTER}")
wait("the downloads button appears", lambda: control("Descargas", "Button"))
wait("the page stays", lambda: titled("Example Domain"), 5)
click("Descargas")
wait("progress shows", lambda: control(f"Cancelar {file}", "Button"), 3)
shot("12-download")
wait("the download ends", lambda: control(f"Quitar {file} de la lista", "Button"), 15)
keys("{ESC}^j")
wait("the list has the file", lambda: control(file, "Button"), 5)
shot("12-downloads")
keys("{ESC}")

keys("^l" + site + slow + "{ENTER}")
wait("the slow download starts", lambda: keys("^j") or control(f"Cancelar {slow}", "Button"), 8)
keys("{ESC}")
main = titled("Example Domain")
main.minimize()
time.sleep(0.5)
for _ in range(2):
    win32gui.PostMessage(main.handle, win32con.WM_CLOSE, 0, 0)
wait("closing it while minimized shows the window with the question", lambda: control("Seguir", "Button") and not main.is_minimized(), 5)
shot("12-downloads-question")
click("Seguir")
wait("the question is asked once, and the window can be used again", lambda: not control("Seguir", "Button") and main.is_enabled(), 5)

second, started = launch(site + "opened.html")
wait("a second copy hands over its address and leaves", lambda: second.poll() is not None, 10)
wait("the address opens in this window", lambda: titled("Abierta sin enlace"))
timings.append(f"link from another app {time.time() - started:.2f} s")
keys("^w")

# Widgets, with the real services
keys("^lhttps://example.com{ENTER}")
wait("a page to follow", lambda: titled("Example Domain"))
time.sleep(1)
click("Menú")
click("Añadir a blank.home")
shot("13-add-to-home")
click("Ver si cambia esta página")
click("Añadir")
wait("the page is added", lambda: control("Ver", "Button"), 5)
click("Ver")
wait("the followed page is read out of sight", lambda: control("Example Domain", "Button") and text("Sin cambios"), 40)
press("Añadir widget")
shot("13-catalog")
press("Añadir Gmail")
wait("Gmail says what it will read", lambda: text("remitente y el asunto"), 5)
shot("13-gmail-consent")
click("Añadir")
press("Añadir Notas")
press("Añadir Dólar y UF")
press("Añadir YouTube")
keys("{ESC}")
wait("the note is on the home screen", lambda: text("Notas"))
wait("Gmail asks to sign in", lambda: text("Inicia sesión en Gmail"), 25)
note = wait("the note can be written", lambda: named("Escribe lo que no quieras olvidar", "Edit"))
if note:
    note.set_focus()
    keys("Comprar entradas")
    time.sleep(1)
    wait("the note is saved", lambda: "Comprar entradas" in (pathlib.Path(environment["BLANK_PROFILE"]) / "widgets.json").read_text("utf-8"), 5)
# mindicador.cl is sometimes down for hours. Only then may the widget go without data, and it has to offer to try again.
if wait("the indicators arrive, or can be tried again", lambda: text("% desde el") or control_with("Reintentar"), 40) and not text("% desde el"):
    if answers("https://mindicador.cl/api") and answers("https://mindicador.cl/api/dolar"):
        press(control_with("Reintentar").window_text())
        wait("the indicators arrive, because their service answers", lambda: text("% desde el"), 25)
    else:
        print("::warning::mindicador.cl did not answer")
press("Configurar")
keys("@ChromeDevs{TAB}")
shot("13-youtube-settings")
click("Guardar")
# YouTube turns some of GitHub's computers away. Only then may the widget go without videos, and it has to say so.
if wait("the videos arrive, or can be tried again", lambda: text("@ChromeDevs") is None and text("hace ") or control_with("Reintentar"), 40) and not text("hace "):
    print("widgets:", ascii([item.window_text() for item in windows()[0].descendants(control_type="Text")]), flush=True)
    if answers("https://www.youtube.com/@ChromeDevs") and answers("https://www.youtube.com/feeds/videos.xml?channel_id=UCnUYZLuoy1rq1aVMwx4aTzw"):
        press(control_with("Reintentar").window_text())
        wait("the videos arrive, because YouTube answers", lambda: text("hace "), 25)
    else:
        print("::warning::YouTube did not answer")
time.sleep(2)
shot("13-widgets")
mouse.scroll(coords=(box.left + 60, middle[1]), wheel_dist=-6)
shot("13-widgets-below")

keys("^+n")
wait("private window opens", lambda: titled("Privada"))
time.sleep(2)
keys("^l" + site + "{ENTER}")
wait("private page loads", lambda: titled("Prueba bloqueado · blank. · Privada"))
shot("13-private")
keys("^w")
wait("private window closes", lambda: not titled("Privada"))

click("Maximizar")
time.sleep(1)
shot("14-maximized")
click("Restaurar")

click("Cerrar ventana")
wait("app closes", lambda: app.poll() is not None)

app, started = launch(site)
wait("second start opens the address it is given", lambda: titled("Prueba bloqueado"))
timings.append(f"second start with page {time.time() - started:.2f} s")
wait("the tabs of the last time are back", lambda: control("Example Domain", "Button"))
wait("favorite was remembered", lambda: control("Quitar de favoritos", "Button"))
shot("15-second-start")
app.terminate()

summary = f"text {scale:.0%}: {len(failures)} failures {failures} | " + " | ".join(timings)
# GitHub shows this line on the run's page.
print(f"::{'error' if failures else 'notice'}::{summary}")
sys.exit(bool(failures))
