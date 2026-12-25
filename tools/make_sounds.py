"""Makes the menu sounds: five for each theme, all synthesised here, nothing sampled.

    python3 tools/make_sounds.py src/main/resources/assets/clover

Needs numpy, and ffmpeg with libvorbis.
"""
import json, os, subprocess, sys
import numpy as np

SR = 44100
rng = np.random.default_rng(4)


def t(d): return np.arange(int(SR * d)) / SR
def hz(note): return 440 * 2 ** ((note - 69) / 12)
def fade(x, a=.002, r=.01):
    n, m = max(1, int(SR * a)), max(1, int(SR * r))
    x = x.copy(); x[:n] *= np.linspace(0, 1, n); x[-m:] *= np.linspace(1, 0, m)
    return x


def mix(*parts):
    """(start in seconds, volume, sound) laid over each other."""
    out = np.zeros(max(int(SR * s) + len(x) for s, _, x in parts))
    for s, v, x in parts:
        i = int(SR * s); out[i:i + len(x)] += v * x
    return out


def tone(f, d, partials, attack=.002):
    """Partials as (ratio, volume, seconds to fall by 1/e)."""
    x = t(d)
    return fade(sum(v * np.exp(-x / k) * np.sin(2 * np.pi * f * r * x) for r, v, k in partials if f * r < 16000), attack)


def band(d, lo, hi, env):
    """Noise between two frequencies, shaped by env(time)."""
    n = int(SR * d); spec = np.fft.rfft(rng.standard_normal(n)); f = np.fft.rfftfreq(n, 1 / SR)
    spec *= 1 / (1 + (lo / np.maximum(f, 1)) ** 4) / (1 + (f / hi) ** 4)
    x = np.fft.irfft(spec, n); x /= np.abs(x).max()
    return fade(x * env(t(d)))


def glide(f0, f1, d, k, bend=.03):
    x = t(d); f = f1 + (f0 - f1) * np.exp(-x / bend)
    return fade(np.sin(2 * np.pi * np.cumsum(f) / SR) * np.exp(-x / k))


def string(f, d, bright=.5, decay=.996):
    """A plucked string: a burst of noise going round a loop that dulls it."""
    n = int(SR / f); loop = rng.uniform(-1, 1, n)
    for _ in range(int((1 - bright) * 6)): loop = (loop + np.roll(loop, 1)) / 2
    out = np.empty(int(SR * d) + n)
    for i in range(0, len(out), n):
        k = min(n, len(out) - i); out[i:i + k] = loop[:k]
        loop = decay * (loop + np.roll(loop, 1)) / 2
    return fade(out[:int(SR * d)], .001, .03)


def room(x, seconds, wet, dull=5000):
    n = int(SR * seconds); tail = band(seconds, 200, dull, lambda s: np.exp(-s / (seconds / 5)))
    tail /= np.sqrt((tail ** 2).sum()); size = len(x) + n
    y = np.fft.irfft(np.fft.rfft(x, size) * np.fft.rfft(tail, size), size)
    dry = np.zeros(size); dry[:len(x)] = x
    return dry + wet * y


# ── the instruments, one to a theme ──────────────────────────────────────────

def kalimba(n, d=.45): return tone(hz(n), d, [(1, 1, .16), (2.0, .18, .07), (5.4, .22, .025), (10.1, .06, .01)], .001)
def musicbox(n, d=.7): return tone(hz(n), d, [(1, 1, .28), (3.0, .25, .12), (6.2, .12, .04), (.5, .15, .2)], .001)
def crystal(n, d=.8): return tone(hz(n), d, [(1, .8, .34), (2.76, .5, .20), (5.40, .3, .10), (8.93, .12, .05), (1.004, .5, .34)], .001)
def pad(n, d=.6, a=.05):
    x = t(d); f = hz(n)
    y = sum(np.sin(2 * np.pi * f * (1 + c) * x + 2.2 * np.sin(2 * np.pi * 4.5 * x) * .15) for c in (-.004, 0, .005)) / 3 + .25 * np.sin(4 * np.pi * f * x)
    return fade(y * np.minimum(1, x / a) * np.exp(-np.maximum(0, x - a) / (d / 3.5)), .004, .05)
def bell(n, d=1.0): return tone(hz(n), d, [(1, 1, .42), (2.0, .55, .26), (3.0, .35, .15), (4.2, .25, .09), (.5, .35, .5), (5.4, .12, .05)], .002)
def brass(n, d=.3):
    x = t(d); f = hz(n); grow = np.minimum(1, x / .04)
    return fade(sum(np.sin(2 * np.pi * f * k * x) / k * grow ** k for k in range(1, 8)) * np.exp(-np.maximum(0, x - .08) / (d / 3)), .006, .04)
def drop(n, d=.16, up=1.9): return glide(hz(n), hz(n) * up, d, .045, .05)
def wood(n, d=.16): return tone(hz(n), d, [(1, 1, .035), (2.7, .4, .015), (4.9, .15, .008)], .001)
def flute(n, d=.35):
    x = t(d); f = hz(n)
    y = np.sin(2 * np.pi * f * x + .12 * np.sin(2 * np.pi * 5.2 * x)) + .12 * np.sin(4 * np.pi * f * x)
    e = np.minimum(1, x / .035) * np.exp(-np.maximum(0, x - .1) / (d / 3))
    return fade(y * e + .10 * band(d, 1500, 6000, lambda s: np.interp(s, x, e)), .004, .05)
def ice(n, d=.6): return tone(hz(n), d, [(1, .7, .18), (2.32, .5, .13), (4.25, .4, .07), (6.63, .2, .04)], .001)
def electric(n, d=.6):
    x = t(d); f = hz(n)
    return fade(np.sin(2 * np.pi * f * x + 1.4 * np.exp(-x / .10) * np.sin(2 * np.pi * f * x) + .5 * np.exp(-x / .03) * np.sin(2 * np.pi * f * 7 * x)) * np.exp(-x / (d / 3.2)), .002, .04)
def koto(n, d=.6): return string(hz(n), d, .75, .994) * .9 + .15 * tone(hz(n), d, [(1, 1, .15)])
def vibes(n, d=.8):
    x = t(d); return tone(hz(n), d, [(1, 1, .32), (4.0, .22, .07), (10, .06, .015)], .002) * (1 - .35 * (.5 + .5 * np.sin(2 * np.pi * 6 * x)))
def crackle(d, n, lo=1500):
    out = np.zeros(int(SR * d))
    for _ in range(n):
        c = band(.012, lo, 9000, lambda s: np.exp(-s / .002)); i = rng.integers(0, len(out) - len(c)); out[i:i + len(c)] += c * rng.uniform(.3, 1)
    return out
def puff(d, lo, hi, peak=.3): return band(d, lo, hi, lambda s: np.interp(s / d, [0, peak, 1], [0, 1, 0]) ** 2)


def run(voice, notes, gap, d, falling=.0):
    return mix(*[(i * gap, 1 - falling * i, voice(n, d)) for i, n in enumerate(notes)])


def themes():
    """open, close, on, off, select. On goes up and off comes down in every theme, so they can be told apart by ear."""
    out = {}
    def add(name, wet, seconds, dull=5000, **s): out[name] = {k: room(v, seconds if k in ('open', 'select') else seconds * .5, wet if k in ('open', 'select') else wet * .6, dull) for k, v in s.items()}
    rustle = lambda d: puff(d, 2500, 8000, .25) * (.6 + .4 * np.sin(2 * np.pi * 23 * t(d)))
    add('clover', .25, .5, open=mix((0, .35, rustle(.22)), (.03, 1, run(kalimba, [67, 71, 74], .07, .45))), close=mix((0, .3, rustle(.15)), (0, .9, run(kalimba, [74, 67], .07, .35))),
        on=run(kalimba, [74, 79], .055, .3), off=run(kalimba, [74, 69], .055, .3), select=mix((0, .3, rustle(.25)), (0, 1, run(kalimba, [67, 71, 74, 79], .075, .5))))
    add('rose', .4, .8, open=run(musicbox, [74, 78, 81], .085, .7), close=run(musicbox, [81, 74], .08, .45), on=run(musicbox, [81, 85], .06, .35), off=run(musicbox, [81, 78], .06, .35), select=run(musicbox, [74, 78, 81, 85], .09, .8))
    add('gem', .45, .9, 9000, open=run(crystal, [76, 83], .08, .8), close=run(crystal, [83, 76], .07, .5), on=run(crystal, [83, 88], .045, .4), off=run(crystal, [83, 76], .045, .4), select=run(crystal, [76, 83, 88, 92], .06, .9))
    add('flame', .25, .6, 3500, open=mix((0, .9, puff(.45, 60, 700, .3)), (.05, .5, crackle(.35, 14)), (.05, .5, pad(45, .5))), close=mix((0, .8, puff(.3, 80, 900, .12)), (0, .3, crackle(.2, 5))),
        on=mix((0, .8, puff(.18, 150, 1600, .3)), (0, .5, crackle(.12, 5)), (.02, .6, glide(160, 260, .16, .06, .05))), off=mix((0, .8, puff(.18, 120, 900, .1)), (0, .6, glide(230, 110, .16, .06, .05)), (0, .3, crackle(.1, 3))),
        select=mix((0, 1, puff(.6, 60, 900, .35)), (.05, .6, crackle(.5, 24)), (.08, .6, pad(45, .6)), (.12, .4, pad(52, .6))))
    add('moon', .7, 1.1, 4000, open=mix((0, .7, pad(57, .7, .08)), (.08, .6, pad(64, .7, .08)), (.22, .3, crystal(88, .5))), close=mix((0, .7, pad(64, .45)), (.07, .6, pad(57, .45))),
        on=mix((0, .8, pad(69, .3, .02)), (.05, .7, pad(76, .3, .02))), off=mix((0, .8, pad(69, .3, .02)), (.05, .7, pad(62, .3, .02))), select=mix((0, .7, pad(57, .9, .1)), (.09, .6, pad(64, .9, .1)), (.18, .5, pad(71, .8, .1)), (.3, .3, crystal(88, .6)), (.4, .22, crystal(95, .5))))
    add('crown', .4, .9, open=mix((0, .45, brass(58, .35)), (.10, .5, brass(65, .5)), (.10, .5, bell(82, .8))), close=mix((0, .6, bell(77, .5)), (.08, .6, bell(70, .5))),
        on=run(bell, [77, 82], .06, .4), off=run(bell, [77, 70], .06, .4), select=mix((0, .45, brass(58, .25)), (.11, .45, brass(62, .25)), (.22, .55, brass(65, .6)), (.22, .55, bell(82, .9)), (.30, .35, bell(89, .8))))
    add('shell', .4, .7, open=mix((0, .55, puff(.55, 300, 2500, .4)), (.12, .7, drop(72)), (.22, .6, drop(79))), close=mix((0, .5, puff(.35, 300, 2000, .15)), (.05, .7, drop(72, .16, .6))),
        on=mix((0, .8, drop(74)), (.06, .9, drop(81))), off=mix((0, .8, drop(81, .16, .7)), (.06, .9, drop(74, .16, .6))), select=mix((0, .6, puff(.75, 300, 3000, .45)), (.10, .7, drop(69)), (.19, .7, drop(76)), (.28, .7, drop(81)), (.33, .3, vibes(81, .5))))
    add('laurel', .35, .6, 3500, open=mix((0, .8, wood(62)), (.07, .8, wood(69)), (.12, .6, flute(74, .45))), close=mix((0, .8, wood(69)), (.07, .9, wood(62))), on=run(wood, [69, 74], .06, .16), off=run(wood, [69, 62], .06, .16),
        select=mix((0, .8, wood(62)), (.07, .8, wood(66)), (.14, .8, wood(69)), (.18, .6, flute(74, .3)), (.36, .6, flute(78, .5))))
    crunch = lambda d: crackle(d, 18, 2500) + .3 * puff(d, 3000, 9000, .2)
    add('snowflake', .5, 1.0, 9000, open=mix((0, .5, crunch(.16)), (.06, .6, ice(84)), (.13, .5, ice(91))), close=mix((0, .5, ice(91, .35)), (.06, .5, ice(84, .35)), (0, .4, crunch(.1))),
        on=mix((0, .35, crunch(.06)), (0, .7, ice(86, .35)), (.05, .7, ice(93, .35))), off=mix((0, .35, crunch(.06)), (0, .7, ice(88, .35)), (.05, .7, ice(81, .35))), select=mix((0, .5, crunch(.2)), *[(.05 + i * .055, .6, ice(n)) for i, n in enumerate([81, 86, 91, 96])]))
    add('sun', .4, .9, 4000, open=run(electric, [60, 64, 67], .05, .7), close=run(electric, [67, 60], .07, .45), on=run(electric, [67, 72], .06, .3), off=run(electric, [67, 62], .06, .3), select=run(electric, [60, 64, 67, 71, 74], .055, .9))
    add('sakura', .35, .7, open=run(koto, [62, 69, 74], .08, .7), close=run(koto, [74, 69], .08, .45), on=run(koto, [74, 79], .06, .32), off=run(koto, [74, 70], .06, .32), select=run(koto, [62, 67, 69, 74, 79], .065, .8))
    add('opal', .45, .9, open=run(vibes, [65, 72], .09, .8), close=run(vibes, [72, 65], .08, .5), on=run(vibes, [72, 77], .06, .35), off=run(vibes, [72, 67], .06, .35), select=run(vibes, [65, 69, 72, 76], .08, .9))
    return out


def level(x, target):
    """The same loudness for every theme, by its loudest twentieth of a second as the ear weighs it."""
    f = np.fft.rfftfreq(len(x), 1 / SR); f2 = f * f
    a = 1.26 * 12194 ** 2 * f2 * f2 / ((f2 + 20.6 ** 2) * np.sqrt((f2 + 107.7 ** 2) * (f2 + 737.9 ** 2)) * (f2 + 12194 ** 2))
    w = np.fft.irfft(np.fft.rfft(x) * a, len(x)); n = SR // 20
    loud = max(np.sqrt((w[i:i + n] ** 2).mean()) for i in range(0, max(1, len(w) - n), n // 2))
    x = x * target / loud
    return x * min(1, .89 / np.abs(x).max())


def trim(x):
    loud = np.where(np.abs(x) > .0015)[0]
    return fade(x[:loud[-1] + 1], .001, .03)


if __name__ == '__main__':
    assets = sys.argv[1]; sounds = {}
    for theme, moments in themes().items():
        os.makedirs(f'{assets}/sounds/menu/{theme}', exist_ok=True)
        for moment, x in moments.items():
            x = trim(level(x, {'open': .11, 'close': .085, 'on': .10, 'off': .09, 'select': .12}[moment]))
            path = f'{assets}/sounds/menu/{theme}/{moment}.ogg'
            subprocess.run(['ffmpeg', '-v', 'error', '-y', '-f', 'f32le', '-ar', str(SR), '-ac', '1', '-i', '-', '-map_metadata', '-1', '-fflags', '+bitexact', '-flags:a', '+bitexact',
                            '-c:a', 'libvorbis', '-q:a', '4', path], input=x.astype('<f4').tobytes(), check=True)
            sounds[f'menu.{theme}.{moment}'] = {'sounds': [f'clover:menu/{theme}/{moment}']}
            print(f'{theme:10}{moment:7} {len(x) / SR:.2f}s peak {np.abs(x).max():.2f}')
    json.dump(sounds, open(f'{assets}/sounds.json', 'w'), indent=2)
