#!/usr/bin/env python3
"""Переводит анимации скелета из Blockbench (.bbmodel, формат free: root/head/body/right_arm/left_arm/right_leg/left_leg)
в компактный JSON для мода (assets/kitkatvisuals/emotes/<id>.json).

Использование: python3 tools/bbmodel_to_emote.py файл1.bbmodel файл2.bbmodel ...
Кости катаны, брёвен и прочего реквизита пропускаются: мод анимирует только тело игрока.
Формат: {"id","length","loop","bones":{кость:{"r":[[t,x,y,z,i],...],"p":[...]}}}
        r = вращение в градусах, p = смещение в пикселях, i = 1 (плавно, catmull-rom) или 0 (линейно)
"""
import json, os, sys

BONES = ("root", "head", "body", "right_arm", "left_arm", "right_leg", "left_leg")
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "main", "resources", "assets", "kitkatvisuals", "emotes")


def convert(path):
    d = json.load(open(path, encoding="utf-8"))
    anim = d["animations"][0]
    names = {}

    def collect(nodes):
        for n in nodes:
            if isinstance(n, dict):
                names[n["uuid"]] = n["name"]
                collect(n.get("children", []))
    collect(d["outliner"])
    bones = {}
    for uid, an in anim["animators"].items():
        bone = names.get(uid)
        if bone not in BONES:
            continue
        entry = {}
        for channel, key in (("rotation", "r"), ("position", "p")):
            kfs = sorted((k for k in an["keyframes"] if k["channel"] == channel), key=lambda k: k["time"])
            rows = []
            for k in kfs:
                p = k["data_points"][0]
                rows.append([round(float(k["time"]), 4), round(float(p["x"]), 3), round(float(p["y"]), 3), round(float(p["z"]), 3),
                             1 if k.get("interpolation") == "catmullrom" else 0])
            if rows and any(any(abs(v) > 1e-6 for v in r[1:4]) for r in rows):
                entry[key] = rows
        if entry:
            bones[bone] = entry
    return {"id": anim["name"], "length": float(anim["length"]), "loop": anim.get("loop") == "loop", "bones": bones}


if __name__ == "__main__":
    os.makedirs(OUT, exist_ok=True)
    for f in sys.argv[1:]:
        e = convert(f)
        with open(os.path.join(OUT, e["id"] + ".json"), "w", encoding="utf-8") as fh:
            json.dump(e, fh, separators=(",", ":"))
        n = sum(len(v.get("r", [])) + len(v.get("p", [])) for v in e["bones"].values())
        print("%-14s длина %.1f c, %s, костей %d, ключей %d" % (e["id"], e["length"], "цикл" if e["loop"] else "один раз", len(e["bones"]), n))
