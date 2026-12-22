"""The box's network drive for e2e/laufwerk_e2e.sh: the real Samba image, started from laib's own unit by its test
harness (templates/file-share/tests/samba_box.py), and one phone's account. Commands come as files in the working
folder: `weg` removes the phone as Homes does, `aus` stops the drive.

  python3 e2e/laufwerk.py <laib's checkout> <port>
"""
import sys, time
from pathlib import Path

sys.path.insert(0, sys.argv[1] + "/templates/file-share/tests")
import samba_box  # noqa: E402

PHONE = "0a1b2c3d4e5f"


class Box(samba_box.Box):
    def podman(self, *a, **kw):
        return super().podman(*((a[0], "-p", sys.argv[2] + ":445") + a[1:] if a[0] == "run" else a), **kw)


def tree(data):
    for f in ("music/lied.mp3", "Ben/geheim.txt"):
        (data / f).parent.mkdir(parents=True, exist_ok=True)
        (data / f).write_text("alle")


box = Box(tree=tree)
try:
    box.phone("anna", PHONE)
    Path("laufwerk.da").touch()
    while not Path("aus").exists():
        if Path("weg").exists():
            print(box.sh("smbstatus -p")[1], flush=True)
            box.line("forget " + PHONE)
            box.wait(lambda: PHONE not in box.sh("cat /samba-accounts/devices; smbstatus -p")[1], "the phone gone", 20)
            Path("weg").unlink()
        time.sleep(0.5)
finally:
    box.close()
    Path("aus.fertig").touch()
