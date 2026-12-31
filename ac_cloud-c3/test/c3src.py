"""#2216 step 6: a Kotlin source of this app is in app/src/main/java or, when the wasm page compiles it too, in
app/src/commonMain/kotlin, or (#2503) in libs:c3-stores. The testers name a file by its src/main/java path and read it through here, wherever it lives."""
import os

MAIN, COMMON = "/src/main/java/", "/src/commonMain/kotlin/"


LIB = "ab_cloud-libs-shared/libs/c3-stores/src/commonMain/kotlin/"


def _lib_twin(path):
    """<app>/app/src/{main/java,commonMain/kotlin}/X as libs:c3-stores' X (the library sits beside the app's directory)."""
    for mark in ("app/src" + MAIN[4:], "app/src" + COMMON[4:]):
        head, found, tail = path.partition(mark)
        if found:
            return os.path.join(head or ".", "..", LIB + tail)
    return None


def at(path):
    """The file's commonMain or library twin when it is there, else the path as given."""
    twin = path.replace(MAIN, COMMON)
    if os.path.isfile(twin):
        return twin
    lib = _lib_twin(path)
    return lib if lib and os.path.isfile(lib) else path


def walk(top):
    """os.walk over a source directory of src/main/java, its commonMain twin AND its library twin (nothing drops out of a scan by moving)."""
    tops = [top]
    base = top.rstrip("/") + "/"
    twin = base.replace(MAIN, COMMON).rstrip("/")
    if twin != top.rstrip("/"):
        tops.append(twin)
    lib = _lib_twin(base)
    if lib:
        tops.append(lib.rstrip("/"))
    for t in tops:
        yield from os.walk(t)


def files(directory):
    """The full paths of the files of one package, both source sets."""
    out = []
    for dp, dirs, names in walk(directory):
        out += [os.path.join(dp, n) for n in names]
        dirs.clear()
    return out
