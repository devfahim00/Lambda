import ast
import inspect
import json

LETTERS = "ABCD"


def check(code):
    """Returns an error message, or "" if the code looks usable."""
    try:
        tree = ast.parse(code)
    except SyntaxError as e:
        return "Syntax error on line %s: %s" % (e.lineno, e.msg)
    if not any(isinstance(n, ast.FunctionDef) and n.name == "scan" for n in tree.body):
        return "The code must define: def scan(image_path)"
    return ""


def _mark(v):
    if v is None:
        return "-"
    if isinstance(v, (list, tuple, set)):
        v = list(v)
        return "*" if len(v) > 1 else (_mark(v[0]) if v else "-")
    s = str(v).strip().upper()
    if s in ("1", "2", "3", "4"):
        return LETTERS[int(s) - 1]
    if s in ("", "-"):
        return "-"
    return s if len(s) == 1 and s in LETTERS else "*"


def run(code, image_path, debug_path, key=""):
    ns = {"__name__": "omr_profile"}
    exec(compile(code, "profile.py", "exec"), ns)
    return _call(ns["scan"], image_path, debug_path, key)


def run_builtin(image_path, debug_path, key=""):
    """The bundled Lambda OMR-100 reader. Not shown or editable in the app."""
    import builtin_omr
    return _call(builtin_omr.scan, image_path, debug_path, key)


def _call(fn, image_path, debug_path, key):
    params = inspect.signature(fn).parameters
    extra = {}
    if "key" in params:
        extra["key"] = key
    elif "key_path" in params and any(c in LETTERS for c in key):
        key_file = debug_path + ".key.txt"
        with open(key_file, "w") as f:
            f.write(key)
        extra["key_path"] = key_file
    result = fn(image_path, **extra)
    if not isinstance(result, dict):
        result = {"answers": result}
    answers = result.get("answers")
    if answers is None:
        raise ValueError('scan() returned no "answers"')
    if isinstance(answers, dict):
        by_number = {int(k): v for k, v in answers.items()}
        answers = [by_number.get(i) for i in range(1, 101)]
    text = "".join(_mark(v) for v in answers)[:100].ljust(100, "-")

    debug = None
    for name in ("debug", "debug_image", "debug_image_path"):
        if result.get(name) is not None:
            debug = result[name]
            break
    saved = ""
    if isinstance(debug, str):
        saved = debug
    elif debug is not None:
        from PIL import Image
        if not isinstance(debug, Image.Image):
            import numpy as np
            img = np.asarray(debug)
            if img.ndim == 3:
                img = img[:, :, 2::-1]  # OpenCV images are BGR
            debug = Image.fromarray(np.ascontiguousarray(img))
        debug = debug.convert("RGB")
        debug.thumbnail((1400, 2400))
        debug.save(debug_path, "JPEG", quality=90)
        saved = debug_path
    return json.dumps({
        "answers": text,
        "roll": str(result.get("roll") or ""),
        "reg": str(result.get("reg") or ""),
        "debug": saved,
    })
