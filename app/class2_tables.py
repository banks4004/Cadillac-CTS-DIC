"""app/class2.json -> the app's Class2Table.java and app/class2-reference.html (not committed), with checks.
Run by build.py on every build.

The JSON is the one source of truth for what Class 2 bytes mean; this turns it into Java (so the app
needs no JSON reader) and refuses a table or code that can't be right:
  - names are unique, and every letter a value or 'where' names is in its frame
  - no two messages match the same frame, except one marked 'also'
  - every name the Java code asks Class2 for (match, command, setting, ...) is in the table
    python app/class2_tables.py          # just check, and write the Java and the reference page
"""
import json
import os
import re
import sys

APP = os.path.dirname(os.path.abspath(__file__))     # app/, beside build.py
JSON_PATH = os.path.join(APP, "class2.json")

LEVELS = {"none": "NONE", "info": "INFO", "warn": "WARN", "alert": "ALERT", "active": "ACTIVE",
          "trac": "TRAC", "hidden": "HIDDEN"}


class TableError(Exception):
    pass


# ---------- frame patterns (the same grammar as Class2.Pattern) ----------

def byte_set(spec):
    """The byte values a token allows: 8A, ??, ?A, A?, A0-A3, joined with |."""
    out = set()
    for alt in spec.split("|"):
        if alt == "??":
            return set(range(256))
        if "-" in alt:
            lo, hi = int(alt[:2], 16), int(alt[3:5], 16)
            out.update(range(lo, hi + 1))
        elif alt[0] == "?":
            out.update(b for b in range(256) if b & 15 == int(alt[1], 16))
        elif alt[1] == "?":
            hi = int(alt[0], 16) << 4
            out.update(range(hi, hi + 16))
        else:
            out.add(int(alt, 16))
    return out


def parse(frame, where, context):
    """(allowed sets per place, letter -> place, first optional place)."""
    tokens = frame.split()
    sets, letters, first_optional = [], {}, len(tokens)
    for i, tok in enumerate(tokens):
        if tok.startswith("["):
            first_optional = min(first_optional, i)
            tok = tok[1:]
        tok = tok.rstrip("]")
        if re.fullmatch(r"[a-z]{2}", tok):
            if tok in letters:
                raise TableError(f"{context}: letter {tok} twice in {frame}")
            letters[tok] = i
            sets.append(byte_set(where[tok]) if tok in where else set(range(256)))
        elif re.fullmatch(r"(\?\?|[0-9A-F?]{2}(-[0-9A-F]{2})?)(\|[0-9A-F?]{2}(-[0-9A-F]{2})?)*", tok):
            sets.append(byte_set(tok))
        else:
            raise TableError(f"{context}: can't read '{tok}' in {frame}")
    for w in where:
        if w not in letters:
            raise TableError(f"{context}: 'where' names {w}, which isn't in {frame}")
    return sets, letters, first_optional


def overlap(a, b):
    """Whether some frame could match both messages."""
    sa, sb = a["_sets"], b["_sets"]
    n = min(len(sa), len(sb))
    if a.get("exact_length") and len(sb) > len(sa) and b["_need"] > len(sa):
        return False
    if b.get("exact_length") and len(sa) > len(sb) and a["_need"] > len(sb):
        return False
    for i in range(n):
        x, y = sa[i], sb[i]
        if i == 0 and (a.get("answers_only") or b.get("answers_only")):
            x = {v for v in x if v & 15 != 9}
            y = {v for v in y if v & 15 != 9}
        if not (x & y):
            return False
    return True


# ---------- Java ----------

def jstr(s):
    if s is None:
        return "null"
    return '"' + s.replace("\\", "\\\\").replace('"', '\\"') + '"'


def num(x):
    return repr(float(x)) if isinstance(x, float) else str(x)


def value_java(v, letters, context, is_command):
    for letter in v["bytes"].split():
        if letter not in letters:
            raise TableError(f"{context}: value {v['name']} uses {letter}, which isn't in the frame")
    out = f"\n            .value({jstr(v['name'])}, {jstr(v['bytes'])})"
    if v.get("signed"):
        out += ".signed()"
    if v.get("type", "int") != "int":
        out += f".type({jstr(v['type'])})"
    for key in ("zero", "multiply", "divide", "add"):
        if key in v:
            out += f".{key}({num(v[key])})"
    if "round" in v:
        out += f".round({jstr(v['round'])})"
    if "bit" in v:
        out += f".bit({v['bit']})"
    if "mask" in v:
        out += f".mask(0x{v['mask']})"
    if "percent_of" in v:
        out += f".percentOf({v['percent_of']})"
    for k, label in v.get("names", {}).items():
        out += f".label(0x{k}, {jstr(label)})"
    if "map" in v and not is_command:
        for k, to in v["map"].items():
            out += f".map(0x{k}, {to})"
        out += f".otherwise({v.get('else', -1)})"
    if is_command:
        if "map" in v:
            for k, b in v["map"].items():
                out += f".encodeMap({jstr(k)}, 0x{b})"
        if "encode" in v:
            e = v["encode"]
            mn = e.get("min")
            mx = e.get("max")
            out += (f".encode({num(e.get('multiply', 1))}, {num(e.get('divide', 1))}, {num(e.get('add', 0))}, "
                    f"{jstr(e.get('round'))}, {'null' if mn is None else mn}, {'null' if mx is None else mx})")
    return out


def where_text(where):
    return ";".join(f"{k}={v}" for k, v in where.items())


def setting_java(s, context):
    tokens = s["answer"].split()
    where = s.get("where", {})
    sets, letters, _ = parse(s["answer"], where, context)
    function, module = tokens[1], tokens[2]
    if not re.fullmatch(r"[0-9A-F]{2}", function) or not re.fullmatch(r"[0-9A-F]{2}", module):
        raise TableError(f"{context}: the answer must name its function and module bytes: {s['answer']}")
    if "ii" not in letters or letters["ii"] != 3:
        raise TableError(f"{context}: the answer's 4th byte must be ii, the item")
    item = min(sets[3]) & 0x7F
    out = (f"\n        t.setting({jstr(s['name'])}, {jstr(s['label'])}, {jstr(s['read'])}, "
           f"0x{function}, 0x{module}, 0x{item:02X})")
    d = s["decode"]
    if "on" in d:
        on = d["on"]
        index = letters[on["bytes"]] - 3
        if "bit" in on:
            out += f"\n            .decodeOn({index}, {on['bit']}, -1)"
        else:
            out += f"\n            .decodeOn({index}, -1, 0x{on['equals']})"
    else:
        val = d["value"]
        index = letters[val["bytes"]] - 3
        if "when_bit" in val:
            out += (f"\n            .decodeValue({index}, {jstr(val['bytes'])}, {letters[val['of']] - 3}, "
                    f"{val['when_bit']}, {val.get('else', 0)})")
        else:
            out += f"\n            .decodeValue({index}, {jstr(val['bytes'])}, -1, -1, 0)"
    for name, bit in s.get("bits", {}).items():
        out += f"\n            .settingBit({jstr(name)}, {bit})"
    w = s["write"]
    for key, method in (("on", "writeOn"), ("off", "writeOff"), ("value", "writeValue")):
        if key in w:
            out += f"\n            .{method}({', '.join(jstr(f) for f in w[key])})"
    if "choices" in s:
        out += f"\n            .choices({', '.join(str(c) for c in s['choices'])})"
    return out + ";"


def generate(table):
    names = set()
    messages = []
    lines = []
    for m in table["messages"]:
        context = "message " + m["name"]
        if m["name"] in names:
            raise TableError(f"{context}: the name is used twice")
        names.add(m["name"])
        sets, letters, need = parse(m["frame"], m.get("where", {}), context)
        m["_sets"], m["_need"] = sets, need
        messages.append(m)
        flags = []
        for key, flag in (("exact_length", "EXACT"), ("answers_only", "ANSWERS_ONLY"), ("also", "ALSO"),
                          ("private", "PRIVATE")):
            if m.get(key):
                flags.append("Class2." + flag)
        line = (f"        t.message({jstr(m['name'])}, {jstr(m['frame'])}, {jstr(m.get('from', ''))}, "
                f"{jstr(where_text(m.get('where', {})))}, {' | '.join(flags) or '0'})")
        for v in m.get("values", []):
            line += value_java(v, letters, context, False)
        for k, c in m.get("constants", {}).items():
            line += f"\n            .constant({jstr(k)}, {num(c)})"
        lines.append(line + ";")

    for i, a in enumerate(messages):
        for b in messages[i + 1:]:
            if not a.get("also") and not b.get("also") and overlap(a, b):
                raise TableError(f"messages {a['name']} and {b['name']} can match the same frame "
                                 f"({a['frame']} / {b['frame']}); make them distinct, or mark one 'also'")

    module_names = {}
    for m in table["modules"]:
        module_names[m["name"]] = m["address"]
        lines.append(f"        t.module(0x{m['address']}, {jstr(m['name'])}, {jstr(m['full'])}, {jstr(m.get('missing'))});")

    feats = table["features"]
    seen_features = set()
    for f in feats["list"]:
        if f["name"] in seen_features:
            raise TableError(f"feature {f['name']}: the name is used twice")
        seen_features.add(f["name"])
        for n in f["needs"]:
            if n not in module_names:
                raise TableError(f"feature {f['name']}: needs {n}, which isn't in 'modules'")
        needs = ", ".join(f"0x{module_names[n]}" for n in f["needs"])
        lines.append(f"        t.feature({jstr(f['name'])}, {jstr(f['label'])}, {'true' if f['sends'] else 'false'}, "
                     f"{jstr(f.get('read_only'))}{', ' + needs if needs else ''});")
    lines.append(f"        t.cannotTell({jstr(feats['cannot_tell'])});")

    vin = table["vin"]
    year = vin["model_year"]
    for ch, y in year["map"].items():
        lines.append(f"        t.vinYear({year['position']}, '{ch}', {y});")
    engine = vin["engine_code"]
    lines.append(f"        t.vinEngine({engine['position']});")
    for ch, name in engine.get("map", {}).items():
        lines.append(f"        t.vinEngineName('{ch}', {jstr(name)});")
    ref = vin["reference"]
    first, last = (int(x) for x in ref["positions"].split("-"))
    if last - first + 1 != len(ref["codes"]):
        raise TableError("vin: the reference codes must fill its positions")
    lines.append(f"        t.vinReference({first}, {jstr(ref['codes'])}, {ref['year']}, {jstr(ref['car'])}, "
                 f"{jstr(ref['tested'])});")

    for w in table["dic"]["warnings"]:
        lines.append(f"        t.warning(0x{w['id']}, Class2.{LEVELS[w['level']]}, {jstr(w['text'])}, "
                     f"{jstr(w.get('dot'))}, {jstr(w.get('banner_on'))}, {jstr(w.get('banner_off'))});")

    amp = table["amp_items"]
    for name, s in amp["steps"].items():
        lines.append(f"        t.steps({jstr(name)}, {s['min']}, {s['max']}, {num(s.get('per_step', 0))});")
    for name, b in amp["presets"].items():
        if name != "about":
            lines.append(f"        t.preset({jstr(name)}, {jstr(b)});")
    for code, name in amp["sound_fields"].items():
        lines.append(f"        t.soundField(0x{code}, {jstr(name)});")
    for it in amp["items"]:
        item, sub = it["item"].split()
        lines.append(f"        t.ampItem(0x{item}, 0x{sub}, {jstr(it['name'])}, {jstr(it['known'])}, "
                     f"{jstr(it.get('about'))});")

    settings = table["settings"]
    seen = set()
    for s in settings["list"]:
        if s["name"] in seen:
            raise TableError(f"setting {s['name']}: the name is used twice")
        seen.add(s["name"])
        lines.append(setting_java(s, "setting " + s["name"]))
    if sorted(settings["read_order"]) != sorted(seen):
        raise TableError("settings: read_order must list every setting once")
    lines.append(f"        t.readOrder({', '.join(jstr(n) for n in settings['read_order'])});")

    commands = set()
    for c in table["commands"]:
        context = "command " + c["name"]
        if c["name"] in commands:
            raise TableError(f"{context}: the name is used twice")
        commands.add(c["name"])
        _, letters, _ = parse(c["frame"], {}, context)
        line = f"        t.command({jstr(c['name'])}, {jstr(c['frame'])}, {jstr(c.get('to', ''))})"
        given = set()
        for v in c.get("values", []):
            line += value_java(v, letters, context, True)
            given.update(v["bytes"].split())
        missing = set(letters) - given
        if missing:
            raise TableError(f"{context}: no value for {', '.join(sorted(missing))}")
        lines.append(line + ";")

    java = ["// Generated by app/class2_tables.py from app/class2.json on every build. Don't edit:",
            "// change the JSON, the one source of truth for Class 2.",
            "package io.github.banks4004.ctsdic;",
            "",
            "final class Class2Table {",
            "",
            "    private Class2Table() {",
            "    }",
            "",
            "    static void load(Class2.Table t) {"]
    java += lines
    java += ["    }", "}", ""]
    return "\n".join(java), names, commands, seen, set(amp["steps"]), seen_features


# ---------- the HTML reference ----------

def esc(t):
    return str(t).replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")


def value_text(v):
    """One value as a person would read it: 'kmh = hh ll / 128 km/h'."""
    src = v["bytes"] + (" (signed)" if v.get("signed") else "")
    if "bit" in v:
        return f"{v['name']} = bit {v['bit']} of {v['bytes']}"
    expr = src
    if "mask" in v:
        expr = f"{expr} & {v['mask']}"
    if "map" in v:
        pairs = ", ".join(f"{k} → {t}" for k, t in v["map"].items())
        return f"{v['name']} = {expr}: {pairs}" + (f", else {v['else']}" if "else" in v else "")
    if "percent_of" in v:
        expr = f"{expr} × 100 / {v['percent_of']}"
    if v.get("zero"):
        expr = f"({expr} − {v['zero']})"
    if "multiply" in v:
        expr = f"{expr} × {v['multiply']}"
    if "divide" in v:
        expr = f"{expr} / {v['divide']}"
    if "add" in v:
        expr = f"{expr} {'+' if v['add'] >= 0 else '−'} {abs(v['add'])}"
    out = f"{v['name']} = {expr}"
    if v.get("round"):
        out += ", rounded " + v["round"].replace("_", " ")
    if v.get("unit"):
        out += " " + v["unit"]
    if v.get("names"):
        out += " (" + ", ".join(f"{k} {t}" for k, t in v["names"].items()) + ")"
    if v.get("meaning"):
        out += ": " + v["meaning"]
    return out


def frame_html(m):
    f = f"<code>{esc(m['frame'])}</code>"
    for k, w in m.get("where", {}).items():
        f += f"<br><span class=sub>{esc(k)} = {esc(w)}</span>"
    flags = [t for k, t in (("exact_length", "exact length"), ("answers_only", "answers only"),
                            ("also", "also"), ("private", "private")) if m.get(k)]
    if flags:
        f += "<br>" + " ".join(f"<span class=tag>{t}</span>" for t in flags)
    return f


CSS = """
:root { --bg:#fff; --fg:#1d2025; --dim:#5d6470; --line:#dde1e6; --head:#f3f5f7; --code:#eef1f4; --tag:#e6eefb; --tagfg:#2b62c4; }
@media (prefers-color-scheme: dark) { :root { --bg:#111316; --fg:#e8eaed; --dim:#9aa1ab; --line:#2a2f36; --head:#181b20; --code:#20242a; --tag:#182338; --tagfg:#8db4ff; } }
* { box-sizing: border-box; }
body { margin:0; background:var(--bg); color:var(--fg); font:15px/1.45 system-ui,-apple-system,"Segoe UI",Roboto,sans-serif; }
main { max-width:1400px; margin:0 auto; padding:24px 16px 64px; }
h1 { font-size:24px; margin:0 0 4px; } h2 { font-size:19px; margin:36px 0 6px; }
.sub { color:var(--dim); font-size:13px; }
code { font:13px/1.3 ui-monospace,"Cascadia Mono",Consolas,monospace; background:var(--code); padding:1px 4px; border-radius:4px; white-space:nowrap; }
.wrap { overflow-x:auto; border:1px solid var(--line); border-radius:8px; }
table { border-collapse:collapse; width:100%; min-width:900px; }
th, td { text-align:left; vertical-align:top; padding:7px 10px; border-bottom:1px solid var(--line); }
th { background:var(--head); font-size:13px; color:var(--dim); }
tr:last-child td { border-bottom:0; }
.tag { display:inline-block; font-size:11px; padding:0 6px; border-radius:99px; background:var(--tag); color:var(--tagfg); margin-top:3px; }
ul { margin:6px 0; padding-left:20px; }
"""


def reference_html(table):
    h = ["<!doctype html><html lang=en><head><meta charset=utf-8>",
         "<meta name=viewport content='width=device-width, initial-scale=1'><title>Class 2 Reference</title>",
         "<style>" + CSS + "</style></head><body><main>",
         f"<h1>Class 2 Reference</h1><p class=sub>{esc(table['title'])}. Made by the app's build from "
         "<code>app/class2.json</code>, the one source of truth: change the JSON, not this page.</p>",
         "<h2>How to read it</h2><ul>" + "".join(f"<li>{esc(t)}</li>" for t in table["how_to_read"]) + "</ul>"]
    add = h.append

    add("<h2>Modules</h2><div class=wrap><table><tr><th>Address</th><th>Name</th><th>What</th></tr>")
    for m in table["modules"]:
        add(f"<tr><td><code>{m['address']}</code></td><td>{esc(m['name'])}</td><td>{esc(m['full'])}</td></tr>")
    add("</table></div>")

    add(f"<h2>Messages ({len(table['messages'])})</h2>"
        "<p class=sub>What the app reads off the bus, and what is known but not used.</p>")
    add("<div class=wrap><table><tr><th>Name</th><th>Frame</th><th>From</th><th>Meaning</th><th>Values</th></tr>")
    for m in table["messages"]:
        vals = "<br>".join(esc(value_text(v)) for v in m.get("values", []))
        consts = ", ".join(f"{k} {c}" for k, c in m.get("constants", {}).items())
        if consts:
            vals += f"<br><span class=sub>{esc(consts)}</span>"
        add(f"<tr><td><b>{esc(m['name'])}</b></td><td>{frame_html(m)}</td><td>{esc(m.get('from', ''))}</td>"
            f"<td>{esc(m['meaning'])}</td><td>{vals}</td></tr>")
    add("</table></div>")

    dic = table["dic"]
    add(f"<h2>DIC warnings ({len(dic['warnings'])})</h2><p class=sub>{esc(dic['about'])}</p>")
    add("<div class=wrap><table><tr><th>Id</th><th>Level</th><th>App text</th><th>Dot</th><th>Notes</th></tr>")
    for w in dic["warnings"]:
        notes = []
        if w.get("banner_on"):
            notes.append("banner when on: " + w["banner_on"])
        if w.get("banner_off"):
            notes.append("banner when off: " + w["banner_off"])
        if w.get("about"):
            notes.append(w["about"])
        add(f"<tr><td><code>{w['id']}</code></td><td>{w['level']}</td><td>{esc(w['text'])}</td>"
            f"<td>{esc(w.get('dot', ''))}</td>"
            f"<td class=sub>{esc('; '.join(notes))}</td></tr>")
    add("</table></div>")

    amp = table["amp_items"]
    add(f"<h2>Amp items</h2><p class=sub>{esc(amp['about'])}</p>")
    steps = "; ".join(f"{k} {s['min']} to {s['max']}" + (f", {s['per_step']} a step" if "per_step" in s else "")
                      for k, s in amp["steps"].items())
    presets = "; ".join(f"{k} {b}" for k, b in amp["presets"].items() if k != "about")
    fields = ", ".join(f"{k} {n}" for k, n in amp["sound_fields"].items())
    add(f"<ul><li>Steps: {esc(steps)}</li><li>Tone presets: {esc(presets)}</li><li>Sound fields: {esc(fields)}</li></ul>")
    add("<div class=wrap><table><tr><th>Item</th><th>Name</th><th>Bytes seen</th><th>Notes</th></tr>")
    for it in amp["items"]:
        add(f"<tr><td><code>{it['item']}</code></td><td>{esc(it['name'])}</td><td><code>{it['known']}</code></td>"
            f"<td class=sub>{esc(it.get('about', ''))}</td></tr>")
    add("</table></div>")

    st = table["settings"]
    add(f"<h2>The driver's settings ({len(st['list'])})</h2><p class=sub>{esc(st['about'])} "
        f"Read order: {esc(', '.join(st['read_order']))}.</p>")
    add("<div class=wrap><table><tr><th>Name</th><th>Read</th><th>Answer</th><th>Value</th><th>Write</th></tr>")
    for s in st["list"]:
        d = s["decode"]
        if "on" in d:
            o = d["on"]
            val = f"on = bit {o['bit']} of {o['bytes']}" if "bit" in o else f"on = {o['bytes']} is {o['equals']}"
        else:
            o = d["value"]
            val = "value = " + o["bytes"]
            if "when_bit" in o:
                val += f" when bit {o['when_bit']} of {o['of']} is set, else {o.get('else', 0)}"
        if s.get("bits"):
            val += "; bits: " + ", ".join(f"{k} {b}" for k, b in s["bits"].items())
        if s.get("choices"):
            val += "; choices: " + ", ".join(str(c) for c in s["choices"])
        writes = "<br>".join(f"{k}: " + " + ".join(f"<code>{esc(f)}</code>" for f in fs) for k, fs in s["write"].items())
        where = "".join(f"<br><span class=sub>{esc(k)} = {esc(w)}</span>" for k, w in s.get("where", {}).items())
        add(f"<tr><td><b>{esc(s['name'])}</b><br><span class=sub>{esc(s['label'])}</span></td>"
            f"<td><code>{esc(s['read'])}</code></td><td><code>{esc(s['answer'])}</code>{where}</td>"
            f"<td>{esc(val)}</td><td>{writes}</td></tr>")
    add("</table></div>")

    add(f"<h2>Commands ({len(table['commands'])})</h2><p class=sub>What the app sends.</p>")
    add("<div class=wrap><table><tr><th>Name</th><th>Frame</th><th>To</th><th>Meaning</th><th>Values</th></tr>")
    for c in table["commands"]:
        vals = []
        for v in c.get("values", []):
            if "map" in v:
                t = v["name"] + ": " + ", ".join(f"{k} → {b}" for k, b in v["map"].items())
            else:
                t = value_text(v)
            if "encode" in v:
                e = v["encode"]
                t += "; sent as " + v["name"]
                t += f" × {e['multiply']}" if "multiply" in e else ""
                t += f" / {e['divide']}" if "divide" in e else ""
                t += f" + {e['add']}" if "add" in e else ""
                t += f", rounded {e['round']}" if "round" in e else ""
            vals.append(esc(t))
        add(f"<tr><td><b>{esc(c['name'])}</b></td><td><code>{esc(c['frame'])}</code></td><td>{esc(c.get('to', ''))}</td>"
            f"<td>{esc(c['meaning'])}</td><td>{'<br>'.join(vals)}</td></tr>")
    add("</table></div></main></body></html>")
    return "\n".join(h) + "\n"


# ---------- the names the code asks for ----------

LOOKUPS = {
    "message": re.compile(r'Class2\.(?:match|message|convert|constant)\(\s*"([a-z0-9_]+)"'),
    "command": re.compile(r'Class2\.(?:command|commandText|ampItem|ampItemRaw|itemCode|ampKey|commandCode|decode|decodeInt|encode)\(\s*"([a-z0-9_]+)"'),
    "setting": re.compile(r'Class2\.setting\(\s*"([a-z0-9_]+)"'),
    "steps": re.compile(r'Class2\.steps\(\s*"([a-z0-9_]+)"'),
    "feature": re.compile(r'(?:Class2\.feature|CarCheck\.\w+)\(\s*(?:\w+,\s*)?"([a-z0-9_]+)"'),
}


def check_code(src_dir, known):
    problems = []
    for root, _, files in os.walk(src_dir):
        for f in files:
            if not f.endswith(".java"):
                continue
            text = open(os.path.join(root, f), encoding="utf-8").read()
            for kind, rx in LOOKUPS.items():
                for m in rx.finditer(text):
                    if m.group(1) not in known[kind]:
                        line = text.count("\n", 0, m.start()) + 1
                        problems.append(f"{f}:{line}: {kind} '{m.group(1)}' is not in app/class2.json")
    if problems:
        raise TableError("\n".join(problems))


def build(gen_dir, src_dir):
    """Checks the table and the code, and writes Class2Table.java into gen_dir. Raises TableError."""
    table = json.load(open(JSON_PATH, encoding="utf-8"))
    java, messages, commands, settings, steps, features = generate(table)
    check_code(src_dir, {"message": messages, "command": commands, "setting": settings, "steps": steps,
                         "feature": features})
    out = os.path.join(gen_dir, "io", "github", "banks4004", "ctsdic")
    os.makedirs(out, exist_ok=True)
    with open(os.path.join(out, "Class2Table.java"), "w", encoding="utf-8", newline="\n") as f:
        f.write(java)
    html = reference_html(table)
    ref = os.path.join(os.path.dirname(JSON_PATH), "class2-reference.html")
    if not os.path.exists(ref) or open(ref, encoding="utf-8").read() != html:
        with open(ref, "w", encoding="utf-8", newline="\n") as f:
            f.write(html)
    return table


if __name__ == "__main__":
    try:
        t = build(os.path.join(APP, "build", "gen"), os.path.join(APP, "src"))
    except TableError as e:
        sys.exit("class2.json: " + str(e))
    print(f"ok: {len(t['messages'])} messages, {len(t['dic']['warnings'])} warnings, "
          f"{len(t['settings']['list'])} settings, {len(t['commands'])} commands")
