#!/usr/bin/env python3
"""Generates totems.yml, the totem texts and the resource pack from totems_data.py.

    python3 generate.py [SHADERS]     SHADERS = folder with vanilla shaders per version
                                      (only needed to rebuild the shader overlays)
"""
import colorsys, json, math, os, re, shutil, sys
from PIL import Image
from totems_data import T, E

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', 'src', 'main', 'resources')
PACK = os.path.join(ROOT, 'pack')
CMD = 7100          # custom-model-data = CMD + number
OVERLAY = '\ue7f0'  # screen effect glyph
SUPPORTED = (6, 104)

def rgb(h): return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))
def write(path, text):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, 'w', encoding='utf-8') as f: f.write(text)
def js(path, data): write(path, json.dumps(data, ensure_ascii=False, indent=1) + '\n')

# ---------------------------------------------------------------- textures
BODY = """
................
................
................
....oooooooo....
....oabbbbco....
....obGbbGco....
....obGbbGco....
..ooobbccbcooo..
.oabbbbddbbbcdo.
.obcceeeeeeccdo.
.ooooeeeeeeoooo.
....oeeeeeeo....
....oeeeeeeo....
....oeeeeeeo....
.....occcdo.....
......oooo......""".split()
CROWN = {  # drawn over rows 0-4; h = highlight, a..d = ramp, o = outline
 'leaf':   {0:"......oo........",1:".....obco.oo....",2:".....occoobco..."},
 'fin':    {0:".........oo.....",1:"......ooobo.....",2:".....oabbco....."},
 'halo':   {0:"....hhhhhhhh....",1:"...hh......hh...",2:"....hhhhhhhh...."},
 'fuse':   {0:".........hh.....",1:"........oh......",2:".......oo......."},
 'horns':  {0:".oo..........oo.",1:".obo........obo.",2:".obco......obco.",3:"..obooooooooco.."},
 'bolts':  {0:"..hh........hh..",1:".hh..........hh.",2:"..hh........hh.."},
 'ice':    {0:".....o....o.....",1:"....obo.oobo....",2:"....obcoobco...."},
 'feather':{0:"......oo.oo.....",1:".oo..obooboo.oo.",2:".oboooccoccooboo"[:16]},
 'orbit':  {0:"..h..........h..",1:"................",2:".....h....h....."},
 'roof':   {0:".......oo.......",1:".....ooabo......"[:16],2:"...ooabbccoo...."},
 'bat':    {0:"..oo........oo..",1:"..obo......obo..",2:"..obco.oo.obco.."},
 'ears':   {0:"....oo....oo....",1:"...obco..obco...",2:"...obco..obco..."},
 'brow':   {1:"...oooooooooo...",2:"...oabbbbbbco...",3:"...occccccddo..."},
 'wisp':   {0:"........oo......",1:".....oo.obo.....",2:"....obcoobco...."},
 'split':  {0:"......o..o......",1:".....obo.obo...."[:16],2:"....obbo.occo..."},
 'spikes': {0:"....o..oo..o....",1:"...obo.ob.obo..."[:16],2:"...oboobcoobo..."},
}
def ramp(light, dark):
    """Seven hue-shifted steps between the two theme colours; the outline stays coloured."""
    L, D = rgb(light), rgb(dark)
    step = lambda t: tuple(round(D[i] + (L[i] - D[i]) * t) for i in range(3))
    def tone(c, v, s=1):
        h, sa, va = colorsys.rgb_to_hsv(*[x / 255 for x in c]); return tuple(round(255 * x) for x in colorsys.hsv_to_rgb(h, min(1, sa * s), min(1, va * v)))
    base = {'h': tone(L, 1.15, .55), 'a': step(1), 'b': step(.72), 'c': step(.42), 'd': step(.12)}
    lum = sum(D) / 3
    base['o'] = tone(D, .45, 1.05) if lum > 45 else tone(step(.18), .55)
    base['e'] = tone(D, .8) if lum > 45 else tone(step(.1), .9)
    base['m'] = tone(L, 1.1, .7)  # emblem
    base['n'] = step(.6)
    hue = colorsys.rgb_to_hsv(*[x / 255 for x in L])[0]
    r, g, b = colorsys.hsv_to_rgb((hue + .5) % 1, .75, .95); base['G'] = (round(r * 255), round(g * 255), round(b * 255))
    return base
def texture(t):
    _, _, _, light, dark, *_ = t; crown, emblem = t[9]
    R = ramp(light, dark); grid = [list(r) for r in BODY]
    for y, row in CROWN[crown].items():
        for x, ch in enumerate(row):
            if ch != '.': grid[y][x] = ch
    im = Image.new('RGBA', (16, 16), (0, 0, 0, 0))
    for y, row in enumerate(grid):
        for x, ch in enumerate(row):
            if ch != '.': im.putpixel((x, y), R[ch] + (255,))
    for y, row in enumerate(E[emblem].split()):
        for x, ch in enumerate(row):
            if ch == '#': im.putpixel((5 + x, 9 + y), R['m' if x + y < 5 else 'n'] + (255,))
    return im

def pack():
    shutil.rmtree(PACK, ignore_errors=True)
    A = os.path.join(PACK, 'assets')
    tex = os.path.join(A, 'totemsfy', 'textures', 'item'); os.makedirs(tex)
    entries, overrides = [], []
    for n, t in enumerate(T, 1):
        texture(t).save(os.path.join(tex, t[0] + '.png'))
        model = f'totemsfy:item/{t[0]}'
        js(os.path.join(A, 'totemsfy/models/item', t[0] + '.json'), {'parent': 'minecraft:item/generated', 'textures': {'layer0': model}})
        js(os.path.join(A, 'totemsfy/items', t[0] + '.json'), {'model': {'type': 'minecraft:model', 'model': model}})
        entries.append({'threshold': CMD + n, 'model': {'type': 'minecraft:model', 'model': model}})
        overrides.append({'predicate': {'custom_model_data': CMD + n}, 'model': model})
    vanilla = {'type': 'minecraft:model', 'model': 'minecraft:item/totem_of_undying'}
    entries.append({'threshold': CMD + len(T) + 1, 'model': vanilla})
    # 1.16.5 - 1.21.3 read the model overrides, 1.21.4+ the item definition
    js(os.path.join(A, 'minecraft/models/item/totem_of_undying.json'),
       {'parent': 'minecraft:item/generated', 'textures': {'layer0': 'minecraft:item/totem_of_undying'}, 'overrides': overrides})
    js(os.path.join(A, 'minecraft/items/totem_of_undying.json'),
       {'model': {'type': 'minecraft:range_dispatch', 'property': 'minecraft:custom_model_data', 'index': 0, 'fallback': vanilla, 'entries': entries}})
    # the overlay: a white vignette that the title colour tints
    S = 128; v = Image.new('RGBA', (S, S))
    for y in range(S):
        for x in range(S):
            d = math.hypot((x + .5) / S * 2 - 1, (y + .5) / S * 2 - 1)
            a = max(0, min(1, (d - .72) / .6))
            v.putpixel((x, y), (255, 255, 255, int(round(a * 6)) * 30 if a > 0 else 0))
    # the last column must not be empty, it defines the glyph width
    os.makedirs(os.path.join(A, 'totemsfy/textures/font')); v.save(os.path.join(A, 'totemsfy/textures/font/overlay.png'))
    js(os.path.join(A, 'minecraft/font/default.json'), {'providers': [
        {'type': 'bitmap', 'file': 'totemsfy:font/overlay.png', 'ascent': 61, 'height': 128, 'chars': [OVERLAY]}]})
    base = {'pack': {'description': 'TotemsFy by tearsmilk', 'pack_format': SUPPORTED[0],
                     'supported_formats': {'min_inclusive': SUPPORTED[0], 'max_inclusive': SUPPORTED[1]},
                     'min_format': SUPPORTED[0], 'max_format': SUPPORTED[1]}}
    js(os.path.join(PACK, 'pack.mcmeta'), base)
    texture(T[0]).resize((128, 128), Image.NEAREST).save(os.path.join(PACK, 'pack.png'))
    return base

# ---------------------------------------------------------------- core shaders
# (overlay folder, pack formats, version to take the vanilla file from)
SHADERS = [('shader_1_20_2', (18, 31), '1.20.4'), ('shader_1_20_5', (32, 41), '1.21.1'), ('shader_1_21_2', (42, 62), '1.21.4'),
           ('shader_1_21_6', (63, 68), '1.21.8'), ('shader_1_21_9', (69, 83), '1.21.11'), ('shader_26_1', (84, 96), '26.1.2'),
           ('shader_26_3', (97, 103), '26.3'), ('shader_26_4', (104, 104), '26.4.1')]

def colors_glsl():
    f = lambda h: 'vec3(%s)' % ', '.join('%.3f' % (x / 255) for x in rgb(h))
    return '\n'.join(f'if (id == {n}) return k == 0 ? {f(t[3])} : {f(t[4])}; // {t[0]}' for n, t in enumerate(T, 1))

def shaders(src, base):
    for folder, (lo, hi), version in SHADERS:
        new = os.path.exists(f'{src}/{version}/core/text.vsh'); name = 'text' if new else 'rendertype_text'
        vsh = open(f'{src}/{version}/core/{name}.vsh').read(); fsh = open(f'{src}/{version}/core/{name}.fsh').read()
        loc = (lambda n: f'layout(location = {n}) ') if new else (lambda n: '')
        vs_out = f"// TotemsFy: text coloured (254, 1, N) becomes the full-screen effect of totem N\n{loc(4)}flat out int tfyId;\n{loc(5)}out vec2 tfyPos;\n{loc(6)}out float tfyFade;\n\nvoid main() {{"
        vs_end = """
    tfyId = 0;
    tfyPos = vec2(0.0);
    tfyFade = Color.a;
    ivec3 tfyColor = ivec3(Color.rgb * 255.0 + 0.5);
    if (tfyColor.r == 254 && tfyColor.g == 1) {
        int corner = gl_VertexID % 4;
        tfyId = tfyColor.b;
        tfyPos = vec2(corner < 2 ? -1.0 : 1.0, corner == 0 || corner == 3 ? 1.0 : -1.0);
        gl_Position = vec4(tfyPos * gl_Position.w, gl_Position.zw);
    } else if (tfyColor.r == 63 && tfyColor.g == 0 && tfyColor.b <= 64 && Position.z < 1000.0 && gl_Position.w == 1.0) {
        gl_Position = vec4(2.0, 2.0, 2.0, 1.0); // the drop shadow of that text
    }
}
"""
        vsh = vsh.replace('void main() {', vs_out, 1); vsh = vsh[:vsh.rindex('}')].rstrip() + '\n' + vs_end
        fs_in = f"""{loc(4)}flat in int tfyId;
{loc(5)}in vec2 tfyPos;
{loc(6)}in float tfyFade;

vec3 tfyTheme(int id, int k) {{
    {colors_glsl().replace(chr(10), chr(10) + '    ')}
    return vec3(1.0);
}}

// A burst: rays and a ring run outwards while the title fades out.
vec4 tfyEffect() {{
    float r = length(tfyPos);
    float a = atan(tfyPos.y, tfyPos.x);
    float gone = 1.0 - clamp(tfyFade, 0.0, 1.0);
    float rays = pow(abs(sin(a * float(5 + tfyId % 7) + r * 2.0)), 6.0);
    float ring = smoothstep(0.22, 0.0, abs(r - gone * 1.5));
    float edge = smoothstep(0.55, 1.45, r);
    float strength = (edge * (0.65 + 0.35 * rays) + ring * 0.6) * clamp(tfyFade * 1.4, 0.0, 1.0);
    return vec4(mix(tfyTheme(tfyId, 1), tfyTheme(tfyId, 0), clamp(rays * 0.6 + ring, 0.0, 1.0)), clamp(strength, 0.0, 0.85));
}}

void main() {{"""
        body = """
    if (tfyId > 0) {
        vec4 tfy = tfyEffect();
        if (tfy.a < 0.004) {
            discard;
        }
        %s
        return;
    }""" % ('#ifdef OIT_ALPHA_ONLY\n        discard;\n        #else\n        fragColor = tfy;\n        #endif' if new else 'fragColor = tfy;')
        fsh = fsh.replace('void main() {', fs_in + body, 1)
        out = os.path.join(PACK, folder, 'assets/minecraft/shaders/core')
        write(f'{out}/{name}.vsh', vsh); write(f'{out}/{name}.fsh', fsh)
    js(os.path.join(PACK, 'pack.shaders.mcmeta'), dict(base, overlays={'entries': [
        {'directory': f, 'formats': {'min_inclusive': r[0], 'max_inclusive': r[1]}, 'min_format': r[0], 'max_format': r[1]} for f, r, _ in SHADERS]}))

# ---------------------------------------------------------------- yaml
def y(v):
    if isinstance(v, bool): return 'true' if v else 'false'
    if isinstance(v, (int, float)): return str(v)
    return '"%s"' % v if re.search(r'[#:{}\[\],&*]|^$', str(v)) else str(v)

def totems_yml():
    out = [open(os.path.join(os.path.dirname(os.path.abspath(__file__)), 'totems_header.yml'), encoding='utf-8').read().rstrip(), '', 'totems:']
    for n, t in enumerate(T, 1):
        o = t[10]
        out += [f'  {t[0]}:', f'    number: {n}', f'    color: "{t[3]}"', '    item: TOTEM_OF_UNDYING', f'    custom-model-data: {CMD + n}', f'    charges: {t[7]}']
        for k in ('void-save', 'free-charge-chance'):
            if k in o: out.append(f'    {k}: {y(o[k])}')
        out += [f"    particle: {o['particle']}", f"    sound: {o['sound']}", f"    pitch: {o.get('pitch', 1)}", f'    shop: {{price: {t[8]}}}', '    abilities:']
        out += ['      - {' + ', '.join(f'{k}: {y(v)}' for k, v in a.items()) + '}' for a in t[11]]
        out.append('')
    write(os.path.join(ROOT, 'totems.yml'), '\n'.join(out))

def texts():
    for lang, ni, di in (('ru_ru', 1, 5), ('en_en', 2, 6)):
        p = os.path.join(ROOT, f'messages_{lang}.yml'); s = open(p, encoding='utf-8').read().split('# --- totems ---')[0].rstrip()
        s += '\n\n# --- totems ---\ntotems:\n'
        for t in T:
            s += f'  {t[0]}:\n    name: "<gradient:{t[3]}:{t[4] if sum(rgb(t[4])) > 330 else mix(t[3], t[4])}>&l{t[ni]}</gradient>"\n    description:\n' + ''.join(f'      - "{d}"\n' for d in t[di])
        write(p, s)

def mix(a, b):  # dark theme colours are unreadable on the tooltip, so names end half-way
    A, B = rgb(a), rgb(b); return '#%02X%02X%02X' % tuple(round(A[i] * .55 + B[i] * .45) for i in range(3))

if __name__ == '__main__':
    keep = None
    if len(sys.argv) < 2:  # keep the shader overlays that are already there
        keep = {d: os.path.join(PACK, d) for d in (os.listdir(PACK) if os.path.isdir(PACK) else []) if d.startswith(('shader_', 'pack.shaders'))}
        tmp = PACK + '.keep'; shutil.rmtree(tmp, ignore_errors=True); os.makedirs(tmp)
        for d, p in keep.items(): shutil.move(p, tmp)
    base = pack()
    if keep is None: shaders(sys.argv[1], base)
    else:
        for d in keep: shutil.move(os.path.join(tmp, d), PACK)
        shutil.rmtree(tmp)
    totems_yml(); texts()
    print(len(T), 'totems')
