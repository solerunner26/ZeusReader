# Bolt — the 3D reading owl

Source model: `ZeusReader_Owl.glb` (owner-supplied, vertex-coloured, 76 meshes; quantized copy).

The app does not ship a 3D engine. Instead `owl-render.html` (three.js 0.170, headless Chromium via
`render.js`) renders:

- `assets/owl/owl/<palette>/NN.webp`: 36 turntable frames (every 10°) per plumage colour
  (classic, snowy, midnight, ember, iris, sage) plus `blink.webp`. Colours are re-mapped in HSL on feather
  meshes only (eyes, beak, collar untouched). Studio lighting: key + warm rim + cool rim, Neutral tone mapping.
- `assets/owl/acc/<item>/NN.webp`: one transparent layer per accessory, rendered with the owl as an invisible
  depth mask, so any hat + glasses + scarf + relic stack correctly at every angle.

Frames are 640 px; image space puts the head top at y=0.239 and the feet at y=0.961 (room for tall hats).

Re-render (from a scratch folder with `three@0.170.0` copied to `web/three` and the glb as `web/owl.glb`):
`node render.js jobs.json 640` — see the job list format at the top of `render.js`.
