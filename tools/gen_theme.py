#!/usr/bin/env python3
"""Generates the NightlyFox colour themes from one table so Kotlin and Android XML never drift apart.

Run from the repository root:  python3 tools/gen_theme.py
Writes: android/app/src/main/res/values/{attrs,themes}.xml, res/drawable/{panel_surface,button_surface}.xml
        android/app/src/main/java/com/nightlyfox/ps5/Palettes.kt
To add a theme: add a row to THEMES, add the matching entry to ThemeId (NightTheme.kt), run this script.
"""
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent / "android/app/src/main"
RES, SRC = ROOT / "res", ROOT / "java/com/nightlyfox/ps5"

# name: (style suffix, id, bg, topBar, surface, surfaceHi, stroke, text, textDim, accent, accentDeep, light)
THEMES = {
    "STANDARD": ("", "standard", "07090E", "0B0E15", "12161F", "1A1F2B", "2C3344", "F3F5F9", "98A1B3", "4DA3FF", "0070D1", False),
    "DARK":     (".Dark", "dark", "000000", "090909", "121212", "1E1E1E", "303030", "EDEDED", "9A9A9A", "C8CDD7", "464C5A", False),
    "WHITE":    (".White", "white", "F3F5F9", "FFFFFF", "FFFFFF", "E8ECF3", "D0D6E2", "11151C", "5B6577", "0070D1", "0070D1", True),
    "NEON":     (".Neon", "neon", "05010F", "0A0420", "0F0830", "1B1052", "5230B8", "F6F1FF", "AA9EDB", "00F0FF", "D61FB5", False),
}

def argb(h): return "#FF" + h

attrs = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
for a in ("nfSurface", "nfSurfaceHi", "nfStroke", "nfAccent", "nfText", "nfTextDim", "nfGlass", "nfGlassRim"):
    attrs.append(f'    <attr name="{a}" format="color" />')
attrs.append("</resources>")
(RES / "values/attrs.xml").write_text("\n".join(attrs) + "\n")

def theme_items(t, dialog):
    _, _, bg, top, surf, surfhi, stroke, text, dim, acc, deep, light = t
    items = {
        "android:colorAccent": acc, "android:colorControlNormal": dim, "android:colorControlActivated": acc,
        "android:colorBackground": surf if dialog else bg,
        "android:textColorPrimary": text, "android:textColorSecondary": dim,
        "nfSurface": surf, "nfSurfaceHi": surfhi, "nfStroke": stroke, "nfAccent": acc, "nfText": text, "nfTextDim": dim,
    }
    lines = [f'        <item name="{k}">{argb(v)}</item>' for k, v in items.items()]
    # Liquid Glass dialog body: translucent surface (blurred backdrop shows through) and a light rim.
    glass = "D8FFFFFF" if light else "C2" + surf
    rim = "40000000" if light else "66FFFFFF"
    lines.append(f'        <item name="nfGlass">#{glass}</item>')
    lines.append(f'        <item name="nfGlassRim">#{rim}</item>')
    if dialog:
        lines.append('        <item name="android:windowBackgroundBlurRadius">48dp</item>')
        lines.append('        <item name="android:backgroundDimAmount">0.32</item>')
    lines.append(f'        <item name="android:windowLightStatusBar">{str(light).lower()}</item>')
    lines.append(f'        <item name="android:windowLightNavigationBar">{str(light).lower()}</item>')
    return lines

x = ['<?xml version="1.0" encoding="utf-8"?>', "<resources>"]
for key, t in THEMES.items():
    suffix = t[0]
    bg = t[2]
    # app theme
    x.append(f'    <style name="Theme.NightlyFox{suffix}" parent="{"@android:style/Theme.Material.NoActionBar" if not suffix else "Theme.NightlyFox"}">')
    x += theme_items(t, False)
    x.append(f'        <item name="android:windowBackground">{argb(bg)}</item>')
    x.append(f'        <item name="android:alertDialogTheme">@style/Theme.NightlyFox.Dialog{suffix}</item>')
    x.append('        <item name="android:buttonStyle">@style/Widget.NightlyFox.Button</item>')
    x.append('        <item name="android:spinnerStyle">@style/Widget.NightlyFox.Spinner</item>')
    x.append("    </style>")
    # dialog theme
    x.append(f'    <style name="Theme.NightlyFox.Dialog{suffix}" parent="{"@android:style/Theme.Material.Dialog.Alert" if not suffix else "Theme.NightlyFox.Dialog"}">')
    x += theme_items(t, True)
    x.append('        <item name="android:windowBackground">@drawable/panel_surface</item>')
    for s in ("buttonBarPositiveButtonStyle", "buttonBarNegativeButtonStyle", "buttonBarNeutralButtonStyle", "buttonStyle"):
        x.append(f'        <item name="android:{s}">@style/Widget.NightlyFox.Button</item>')
    x.append('        <item name="android:spinnerStyle">@style/Widget.NightlyFox.Spinner</item>')
    if not suffix:
        x.append('        <item name="android:windowMinWidthMajor">82%</item>')
        x.append('        <item name="android:windowMinWidthMinor">92%</item>')
        x.append('        <item name="android:dialogPreferredPadding">16dp</item>')
    x.append("    </style>")
x += [
    '    <style name="Widget.NightlyFox.Button" parent="@android:style/Widget.Material.Button.Borderless">',
    '        <item name="android:background">@drawable/button_surface</item>',
    '        <item name="android:textColor">?attr/nfText</item>',
    '        <item name="android:textAllCaps">false</item>',
    '        <item name="android:textSize">14sp</item>',
    '        <item name="android:minHeight">42dp</item>',
    '        <item name="android:paddingLeft">12dp</item>',
    '        <item name="android:paddingRight">12dp</item>',
    '        <item name="android:layout_margin">3dp</item>',
    "    </style>",
    '    <style name="Widget.NightlyFox.Spinner" parent="@android:style/Widget.Material.Spinner">',
    '        <item name="android:popupBackground">@drawable/panel_surface</item>',
    "    </style>",
    '    <style name="Theme.NightlyFox.Game" parent="Theme.NightlyFox">',
    '        <item name="android:windowFullscreen">true</item>',
    '        <item name="android:windowBackground">@android:color/black</item>',
    "    </style>",
    "</resources>",
]
(RES / "values/themes.xml").write_text("\n".join(x) + "\n")

(RES / "drawable/panel_surface.xml").write_text('''<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android">
    <solid android:color="?attr/nfGlass" />
    <corners android:radius="26dp" />
    <stroke android:width="1dp" android:color="?attr/nfGlassRim" />
    <padding android:left="8dp" android:top="8dp" android:right="8dp" android:bottom="8dp" />
</shape>
''')
(RES / "drawable/button_surface.xml").write_text('''<?xml version="1.0" encoding="utf-8"?>
<ripple xmlns:android="http://schemas.android.com/apk/res/android" android:color="#404DA3FF">
    <item>
        <shape>
            <solid android:color="?attr/nfSurfaceHi" />
            <corners android:radius="12dp" />
            <stroke android:width="1dp" android:color="?attr/nfStroke" />
        </shape>
    </item>
</ripple>
''')

k = ["// GENERATED by tools/gen_theme.py - edit the table there, not this file.", "package com.nightlyfox.ps5", "",
     "import android.graphics.Color", "", "object Palettes {"]
def c(h): return f"Color.rgb({int(h[0:2],16)}, {int(h[2:4],16)}, {int(h[4:6],16)})"
for key, t in THEMES.items():
    _, _, bg, top, surf, surfhi, stroke, text, dim, acc, deep, light = t
    k.append(f"    val {key} = Palette(bg = {c(bg)}, topBar = {c(top)}, surface = {c(surf)}, surfaceHi = {c(surfhi)}, stroke = {c(stroke)},")
    k.append(f"        text = {c(text)}, textDim = {c(dim)}, accent = {c(acc)}, accentDeep = {c(deep)}, light = {str(light).lower()})")
k.append("}")
(SRC / "Palettes.kt").write_text("\n".join(k) + "\n")
print("generated", list(THEMES))
