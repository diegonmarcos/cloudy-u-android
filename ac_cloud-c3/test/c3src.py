"""#2216 step 6: a Kotlin source of this app is in app/src/main/java or, when the wasm page compiles it too, in
app/src/commonMain/kotlin. The testers name a file by its src/main/java path and read it through here, wherever it lives."""
import os

MAIN, COMMON = "/src/main/java/", "/src/commonMain/kotlin/"


def at(path):
    """The file's commonMain twin when it is there, else the path as given."""
    twin = path.replace(MAIN, COMMON)
    return twin if os.path.isfile(twin) else path


def walk(top):
    """os.walk over a source directory of src/main/java AND its commonMain twin (nothing drops out of a scan by moving)."""
    tops = [top]
    twin = (top.rstrip("/") + "/").replace(MAIN, COMMON).rstrip("/")
    if twin != top.rstrip("/"):
        tops.append(twin)
    for t in tops:
        yield from os.walk(t)


def files(directory):
    """The full paths of the files of one package, both source sets."""
    out = []
    for dp, dirs, names in walk(directory):
        out += [os.path.join(dp, n) for n in names]
        dirs.clear()
    return out
