# Генерация мелодий (5 мягких + 4 сигнала). Нужен numpy. Все лупы бесшовные.
import numpy as np, wave, os
SR = 22050
OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "main", "res", "raw")
os.makedirs(OUT, exist_ok=True)
rng = np.random.default_rng(7)
hz = lambda m: 440 * 2 ** ((m - 69) / 12)
tarr = lambda T: np.arange(int(T * SR)) / SR

def save(name, x, peak):
    x = x / np.max(np.abs(x)) * peak
    with wave.open(os.path.join(OUT, name + ".wav"), "wb") as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR)
        w.writeframes((x * 32767).astype("<i2").tobytes())

def add(buf, start, sig):  # циклическое добавление -> бесшовный луп
    np.add.at(buf, (start + np.arange(len(sig))) % len(buf), sig)

def bell(f, T, decay):
    t = tarr(T)
    s = np.sin(2*np.pi*f*t) + .25*np.sin(2*np.pi*f*2.76*t)*np.exp(-t*2) + .1*np.sin(2*np.pi*f*5.4*t)*np.exp(-t*4)
    return s * np.exp(-t/decay) * (1 - np.exp(-t*300))

def lp(x, fc, order=4):  # циклический фильтр низких частот
    f = np.fft.rfftfreq(len(x), 1/SR)
    return np.fft.irfft(np.fft.rfft(x) / (1 + (f/fc)**order), len(x))

def reverb(x): return x + .35*np.roll(x, int(.37*SR)) + .25*np.roll(x, int(.61*SR))

def pad(buf, chords, seg, amp):
    W = int(seg*1.5*SR); t = np.arange(W)/SR; env = np.sin(np.pi*t/(seg*1.5))**2
    for i in range(int(len(buf)/SR/seg)):
        sig = np.zeros(W)
        for m in chords[i % len(chords)]:
            for d in (-1.5, 0, 1.5):
                sig += np.sin(2*np.pi*hz(m)*2**(d/1200)*t + rng.uniform(0, 6.28))
            sig += .3*np.sin(2*np.pi*hz(m+12)*t)
        add(buf, int((i*seg - seg*.25)*SR), sig*env*amp)

DAWN = [[48,55,59,64], [45,52,55,60], [41,48,52,57], [43,50,55,59]]
pent = [72, 74, 76, 79, 81, 84, 86, 88]

# 1. Рассвет: пады + колокольчики
D = 64; x = np.zeros(D*SR); pad(x, DAWN, 8, .05); pos = 2.0
while pos < D - 1:
    add(x, int(pos*SR), bell(hz(rng.choice(pent)), 6, 1.8)*.16); pos += rng.choice([1.5, 2, 3, 4])
save("soft_dawn", reverb(x), .9)

# 2. Океан: шум волн + низкие пады
D = 48; N = D*SR; x = np.zeros(N); tt = np.arange(N)/SR
pad(x, [[45,52,57,60,64],[41,48,53,57,60],[48,55,60,64,67],[43,50,55,59,62]], 12, .05)
w = lp(rng.normal(size=N), 600); w = w/np.std(w) * .35 * (.5 + .5*np.sin(2*np.pi*6*tt/D))**2
pos = 4.0
while pos < D - 2:
    add(x, int(pos*SR), bell(hz(rng.choice(pent[3:])), 6, 1.5)*.07); pos += rng.choice([5, 7, 9])
save("soft_ocean", x + w, .9)

# 3. Музыкальная шкатулка
D = 48; x = np.zeros(D*SR); pad(x, DAWN, 8, .02)
motif = [79,76,72,76,81,79,76,74, 79,81,84,81,79,76,74,72]
for i in range(int(D/.6)):
    add(x, int(i*.6*SR), bell(hz(motif[i % 16]), 3, .9)*.25)
save("soft_musicbox", reverb(x), .9)

# 4. Лес: ветер, птицы, пад
D = 48; N = D*SR; x = np.zeros(N); tt = np.arange(N)/SR
pad(x, [[41,48,52,57],[48,55,59,64]], 12, .03)
wind = lp(rng.normal(size=N), 900); wind = wind/np.std(wind) * .12 * (.6 + .4*np.sin(2*np.pi*3*tt/D))
def chirp(f0, f1, T=.14):
    t = tarr(T); f = f0 + (f1-f0)*t/T
    return np.sin(2*np.pi*np.cumsum(f)/SR) * np.sin(np.pi*t/T)**2
for _ in range(16):
    s = rng.uniform(1, D-2); b = rng.uniform(2800, 4200)
    for k in range(int(rng.integers(2, 5))):
        a, c = (b, b*rng.uniform(1.2, 1.6)) if k % 2 == 0 else (b*1.4, b)
        add(x, int((s + k*.2)*SR), chirp(a, c)*.12)
save("soft_forest", x + wind, .9)

# 5. Пианино: медленное арпеджио
D = 48; x = np.zeros(D*SR)
prog = [(36,[60,64,67,71]), (33,[57,60,64,67]), (29,[53,57,60,64]), (31,[55,59,62,64])]
def piano(m, T=3.5):
    t = tarr(T); f = hz(m)
    s = sum(a*np.sin(2*np.pi*f*k*t)*np.exp(-t*(1.2+.8*k)) for k, a in enumerate([1, .5, .25, .12, .06], 1))
    return s * (1 - np.exp(-t*200))
for i in range(8):
    bass, up = prog[i % 4]; t0 = i*6
    add(x, int(t0*SR), piano(bass, 6)*.5)
    for j, k in enumerate([0, 1, 2, 3, 2, 1, 2, 1]):
        add(x, int((t0 + j*.75)*SR), piano(up[k])*.3)
save("soft_piano", reverb(x), .9)

# ---- СИГНАЛЫ (цикл 8с) ----
# 1. Колокольчики
x = np.zeros(8*SR)
for c, (root, third) in enumerate([(72, 4), (69, 3), (65, 4), (67, 4)]):
    for k, st in enumerate([0, third, 7, 12, 7, third]):
        add(x, int((c*2 + k*.2)*SR), bell(hz(root + st), 1.2, .5)*.6)
save("alarm_bells", x, .95)

# 2. Пульс: нарастающие группы по 4 писка
x = np.zeros(8*SR)
def beep(m, T=.15):
    t = tarr(T); f = hz(m)
    return (np.sin(2*np.pi*f*t) + np.sin(2*np.pi*3*f*t)/3) * np.exp(-t*14) * (1 - np.exp(-t*800))
for c, m in enumerate([81, 83, 84, 86]):
    for k in range(4): add(x, int((c*2 + k*.25)*SR), beep(m))
save("alarm_pulse", x, .95)

# 3. Маяк: двойной звонок «дин-дон»
x = np.zeros(8*SR)
for i in range(16): add(x, int(i*.5*SR), bell(hz(81 if i % 2 == 0 else 76), 1.5, .6))
save("alarm_lighthouse", x, .95)

# 4. Космос: быстрые синт-арпеджио
x = np.zeros(8*SR)
seq = [72,76,79,84,88,84,79,76, 74,77,81,86,89,86,81,77]
def synth(m, T=.2):
    t = tarr(T); f = hz(m)
    return sum(np.sin(2*np.pi*f*k*t)/k for k in range(1, 7)) * np.exp(-t*12) * (1 - np.exp(-t*600))
for i in range(64): add(x, int(i*.125*SR), synth(seq[i % 16]))
save("alarm_synth", x, .95)
