import ast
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


def run(code, image_path, debug_path):
    ns = {"__name__": "omr_profile"}
    exec(compile(code, "profile.py", "exec"), ns)
    result = ns["scan"](image_path)
    if not isinstance(result, dict):
        result = {"answers": result}
    answers = result.get("answers")
    if answers is None:
        raise ValueError('scan() returned no "answers"')
    if isinstance(answers, dict):
        by_number = {int(k): v for k, v in answers.items()}
        answers = [by_number.get(i) for i in range(1, 101)]
    text = "".join(_mark(v) for v in answers)[:100].ljust(100, "-")

    debug = result.get("debug")
    saved = ""
    if isinstance(debug, str):
        saved = debug
    elif debug is not None:
        import cv2
        import numpy as np
        img = np.asarray(debug)
        if img.shape[1] > 1400:
            img = cv2.resize(img, (1400, int(img.shape[0] * 1400 / img.shape[1])))
        if cv2.imwrite(debug_path, img):
            saved = debug_path
    return json.dumps({
        "answers": text,
        "roll": str(result.get("roll") or ""),
        "reg": str(result.get("reg") or ""),
        "debug": saved,
    })
