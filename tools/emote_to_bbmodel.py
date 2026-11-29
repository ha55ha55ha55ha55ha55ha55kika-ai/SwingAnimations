#!/usr/bin/env python3
"""Обратный конвертер к bbmodel_to_emote.py: собирает из JSON эмоций мода файл Blockbench (.bbmodel, формат free)
со скелетом игрока (root/head/body/right_arm/left_arm/right_leg/left_leg) и анимациями, чтобы посмотреть эмоции в Blockbench
без запуска игры: Animate -> выбрать анимацию -> Play.

Использование:
  python3 tools/emote_to_bbmodel.py                       # все эмоции в один файл emotes_preview.bbmodel
  python3 tools/emote_to_bbmodel.py blow_kiss beckon      # только эти, в один файл
  python3 tools/emote_to_bbmodel.py -o out.bbmodel ...    # свой путь
  python3 tools/emote_to_bbmodel.py --split ...           # по файлу на эмоцию (<id>.bbmodel; их же принимает bbmodel_to_emote.py)
Координаты как в моде: Y вверх, лицо в +Z, правая рука в -X. Цветные кубики: нос (перед), хвост (зад), правая рука красная, левая синяя.
"""
import json, os, sys, uuid

HERE = os.path.dirname(os.path.abspath(__file__))
EMOTES = os.path.join(HERE, "..", "src", "main", "resources", "assets", "kitkatvisuals", "emotes")
BONES = ("root", "head", "body", "right_arm", "left_arm", "right_leg", "left_leg")

# кость: (точка вращения, [(имя куба, от, до, uv-смещение, цвет)])
SKELETON = {
    "head": ((0, 24, 0), [("head", (-4, 24, -4), (4, 32, 4), (0, 0), 3),
                          ("nose", (-1, 26, 4), (1, 28, 5), (0, 0), 0),
                          ("ponytail", (-1, 21, -6), (1, 30, -4), (0, 0), 6)]),
    "body": ((0, 12, 0), [("body", (-4, 12, -2), (4, 24, 2), (16, 16), 4)]),
    "right_arm": ((-6, 22, 0), [("right_arm", (-8, 12, -2), (-4, 24, 2), (40, 16), 0)]),
    "left_arm": ((6, 22, 0), [("left_arm", (4, 12, -2), (8, 24, 2), (32, 48), 1)]),
    "right_leg": ((-2, 12, 0), [("right_leg", (-4, 0, -2), (0, 12, 2), (0, 16), 5)]),
    "left_leg": ((2, 12, 0), [("left_leg", (0, 0, -2), (4, 12, 2), (16, 48), 5)]),
}


def uid():
    return str(uuid.uuid4())


def cube(name, a, b, uv, color):
    w, h, d = b[0] - a[0], b[1] - a[1], b[2] - a[2]
    u, v = uv
    faces = {
        "north": [u + d, v + d, u + d + w, v + d + h],
        "east": [u, v + d, u + d, v + d + h],
        "south": [u + 2 * d + w, v + d, u + 2 * d + 2 * w, v + d + h],
        "west": [u + d + w, v + d, u + 2 * d + w, v + d + h],
        "up": [u + d + w, v + d, u + d, v],
        "down": [u + d + 2 * w, v, u + d + w, v + d],
    }
    return {"name": name, "box_uv": True, "rescale": False, "locked": False, "light_emission": 0,
            "render_order": "default", "allow_mirror_modeling": True, "from": list(a), "to": list(b), "autouv": 0,
            "color": color, "origin": [(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2], "uv_offset": [u, v],
            "faces": {k: {"uv": [float(x) for x in f], "texture": None} for k, f in faces.items()},
            "type": "cube", "uuid": uid()}


def group(name, origin, children):
    return {"name": name, "origin": list(origin), "color": 0, "uuid": uid(), "export": True, "mirror_uv": False,
            "isOpen": True, "locked": False, "visibility": True, "autouv": 0, "children": children}


def build(ids):
    elements, groups, gid = [], {}, {}
    for bone, (pivot, cubes) in SKELETON.items():
        kids = []
        for c in cubes:
            el = cube(*c)
            elements.append(el)
            kids.append(el["uuid"])
        g = group(bone, pivot, kids)
        groups[bone] = g
        gid[bone] = g["uuid"]
    root = group("root", (0, 0, 0), [groups[b] for b in BONES[1:]])
    gid["root"] = root["uuid"]
    anims = []
    for i in ids:
        e = json.load(open(os.path.join(EMOTES, i + ".json"), encoding="utf-8"))
        animators = {}
        for bone, tr in e["bones"].items():
            if bone not in gid:
                continue
            kfs = []
            for key, channel in (("r", "rotation"), ("p", "position")):
                for t, x, y, z, smooth in tr.get(key, []):
                    kfs.append({"channel": channel, "data_points": [{"x": str(x), "y": str(y), "z": str(z)}], "uuid": uid(),
                                "time": t, "color": -1, "interpolation": "catmullrom" if smooth else "linear"})
            animators[gid[bone]] = {"name": bone, "type": "bone", "keyframes": kfs}
        anims.append({"uuid": uid(), "name": e["id"], "loop": "loop" if e["loop"] else "once", "override": False,
                      "length": e["length"], "snapping": 24, "selected": False, "anim_time_update": "", "blend_weight": "",
                      "start_delay": "", "loop_delay": "", "animators": animators})
    return {"meta": {"format_version": "4.10", "model_format": "free", "box_uv": True}, "name": "emotes_preview",
            "model_identifier": "", "visible_box": [1, 1, 0], "variable_placeholders": "", "variable_placeholder_buttons": [],
            "timeline_setups": [], "unhandled_marker_colors": [], "resolution": {"width": 64, "height": 64},
            "elements": elements, "outliner": [root], "textures": [], "animations": anims}


def main(argv):
    out, split, ids = os.path.join(HERE, "emotes_preview.bbmodel"), False, []
    it = iter(argv)
    for a in it:
        if a == "-o":
            out = next(it)
        elif a == "--split":
            split = True
        else:
            ids.append(a)
    if not ids:
        ids = sorted(f[:-5] for f in os.listdir(EMOTES) if f.endswith(".json"))
    if split:
        for i in ids:
            d = build([i])
            d["name"] = i
            p = os.path.join(os.path.dirname(out) if os.path.dirname(out) else ".", i + ".bbmodel")
            json.dump(d, open(p, "w", encoding="utf-8"), ensure_ascii=False)
            print(p)
    else:
        json.dump(build(ids), open(out, "w", encoding="utf-8"), ensure_ascii=False)
        print("%s: %d анимаций" % (out, len(ids)))


if __name__ == "__main__":
    main(sys.argv[1:])
