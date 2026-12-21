# Ситора · Sitora

Ситора модели аслии 3D бо аниматсияи ҳаштсониягӣ аст. Ӯ мижа мезанад, оҳиста нафас мекашад ва сарашро каме мегардонад. Мӯй ва гӯшвораҳояш ҳамроҳи сар ҳаракат мекунанд.

<p align="center">
  <a href="./Sitora.mp4"><img src="./portrait.jpg" width="360" alt="Ситора бо чашмони фирӯзӣ, мӯйи нуқрагун ва ороиши ҳилолшакл"></a>
</p>

[Видеои кӯтоҳ](./Sitora.mp4) · [Модел барои телефон](./Sitora-mobile.glb) · [Модели пурра](./Sitora.glb)

Барои экрани телефон аз нусхаи сабук оғоз кунед. Ҳар ду файл тамоми мавод ва аниматсияро дар худ доранд. Барои такрори ҳаракат дар барномаи худ клипи `Idle`-ро пайваста бозӣ кунед. Рамзи замимаи Android бетағйир мондааст.

## Model files

| Asset | Size | Triangles | Intended use |
| --- | ---: | ---: | --- |
| [Sitora-mobile.glb](./Sitora-mobile.glb) | 1.42 MB | 59,030 | Small on-screen character |
| [Sitora.glb](./Sitora.glb) | 2.43 MB | 117,962 | Close-ups and editing |

Each GLB is a self-contained glTF 2.0 scene in metres. The character stands at the origin, faces +Z and uses +Y as up. The painted lighting uses vertex colors and `KHR_materials_unlit`, with an embedded iris texture. The star chart and camera movement belong to the video preview. The character has no background or floor.

The single `Idle` clip lasts 8 seconds. Play it on repeat. The torso, head, arms, hair and earrings use local node transforms. A morph target named `Blink` closes the eyelids on the `Lashes` mesh. This is a posed character with an idle loop. It has no humanoid skeleton or speech animation.

Both versions passed Khronos glTF Validator with zero errors or warnings and were previewed in Chromium. Measure frame time and power on your target device before continuous use. Pause playback when hidden or the screen is off.

## Rebuild the assets

The original geometry, palette, procedural eye painting and animation curves are in [source](./source). Rebuilding is optional. Run these commands in this directory with Python 3.12 and Node.js 24 to regenerate both GLBs.

```sh
python3 -m venv source/.venv
source/.venv/bin/python -m pip install -r source/requirements.txt
source/.venv/bin/python source/build.py
npm install --prefix source --no-save --no-package-lock meshoptimizer@0.25.0
node source/mobile.cjs
```

The mobile build simplifies the colored meshes while preserving the eye geometry and blink animation. The MP4 and portrait are reference renders and are separate from the build.
