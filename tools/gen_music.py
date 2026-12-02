# Генерация мягкой мелодии (soft.wav, бесшовный луп 64с) и сигнала (alarm.wav). Нужен numpy.
import numpy as np, wave, os
SR = 22050
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "raw")
os.makedirs(OUT, exist_ok=True)
rng = np.random.default_rng(7)
hz = lambda m: 440 * 2 ** ((m - 69) / 12)

def save(name, x, peak):
    x = x / np.max(np.abs(x)) * peak
    with wave.open(os.path.join(OUT, name), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((x * 32767).astype("<i2").tobytes())

def add(buf, start, sig):  # циклическое добавление -> бесшовный луп
    np.add.at(buf, (start + np.arange(len(sig))) % len(buf), sig)

def bell(f, T, decay):
    t = np.arange(int(T * SR)) / SR
    s = np.sin(2*np.pi*f*t) + .25*np.sin(2*np.pi*f*2.76*t)*np.exp(-t*2) + .1*np.sin(2*np.pi*f*5.4*t)*np.exp(-t*4)
    return s * np.exp(-t/decay) * (1 - np.exp(-t*300))

# --- мягкая мелодия: пады Cmaj7 / Am7 / Fmaj7 / G6 + колокольчики пентатоники ---
D = 64; soft = np.zeros(D * SR)
chords = [[48,55,59,64], [45,52,55,60], [41,48,52,57], [43,50,55,59]]
t = np.arange(12 * SR) / SR; env = np.sin(np.pi * t / 12) ** 2
for i in range(8):
    sig = np.zeros_like(t)
    for m in chords[i % 4]:
        for d in (-1.5, 0, 1.5):
            sig += np.sin(2*np.pi*hz(m)*2**(d/1200)*t + rng.uniform(0, 6.28))
        sig += .3*np.sin(2*np.pi*hz(m+12)*t)
    add(soft, int((i*8 - 2) * SR), sig * env * .05)
pent = [72, 74, 76, 79, 81, 84, 86, 88]; pos = 2.0
while pos < D - 1:
    add(soft, int(pos * SR), bell(hz(rng.choice(pent)), 6, 1.8) * .16)
    pos += rng.choice([1.5, 2, 3, 4])
soft = soft + .35*np.roll(soft, int(.37*SR)) + .25*np.roll(soft, int(.61*SR))  # мягкая реверберация
save("soft.wav", soft, .9)

# --- сигнал: быстрые яркие арпеджио, цикл 8с ---
alarm = np.zeros(8 * SR)
for c, (root, third) in enumerate([(72, 4), (69, 3), (65, 4), (67, 4)]):
    for k, st in enumerate([0, third, 7, 12, 7, third]):
        add(alarm, int((c*2 + k*.2) * SR), bell(hz(root + st), 1.2, .5) * .6)
save("alarm.wav", alarm, .95)
