#!/usr/bin/env python3
"""Генерирует мелодии будильника в app/src/main/res/raw (22050 Гц, моно, 16 бит, бесшовный цикл).
Для каждой мелодии две версии: *_soft (мягкая, для плавного рассвета) и *_main (бодрая, для сигнала).
Запуск: python3 tools/gen_melodies.py   (нужен numpy)"""
import wave, os
import numpy as np

SR = 22050
OUT = os.path.join(os.path.dirname(__file__), '..', 'app', 'src', 'main', 'res', 'raw')
rng = np.random.default_rng(7)

def tt(d): return np.arange(int(SR * d)) / SR
def place(buf, sig, t0):
    """Кладёт звук в буфер с заворачиванием через конец — получается бесшовный цикл."""
    n = len(buf); s = int(t0 * SR) % n
    k = min(len(sig), n - s)
    buf[s:s + k] += sig[:k]
    if k < len(sig):
        rest = sig[k:]
        buf[:len(rest)] += rest[:n]

def env(t, a=0.005, r=0.2):
    e = np.minimum(1, t / a) if a > 0 else np.ones_like(t)
    return e * np.minimum(1, np.maximum(0, (t[-1] - t) / r)) if r > 0 else e

def bell(f, d=3.0, dec=1.6):
    t = tt(d)
    s = (np.sin(2*np.pi*f*t) * np.exp(-t*dec) + 0.5*np.sin(2*np.pi*f*2.76*t) * np.exp(-t*dec*1.8)
         + 0.25*np.sin(2*np.pi*f*5.4*t) * np.exp(-t*dec*3.2))
    return s * np.minimum(1, t/0.003)

def pluck(f, d=1.2):
    t = tt(d); s = np.zeros_like(t)
    for k in range(1, 7):
        s += (1.0/k) * np.sin(2*np.pi*f*k*t) * np.exp(-t*(2.2 + 1.6*k))
    return s * np.minimum(1, t/0.002)

def pad(f, d, a=1.5):
    t = tt(d); s = np.zeros_like(t)
    for det in (-0.004, 0.0, 0.004):
        s += np.sin(2*np.pi*f*(1+det)*t)
    return s/3 * np.minimum(1, t/a) * np.minimum(1, (d - t)/a)

def chirp(f0, f1, d=0.12, vib=40):
    t = tt(d); f = np.linspace(f0, f1, len(t)) + vib*np.sin(2*np.pi*35*t)
    ph = 2*np.pi*np.cumsum(f)/SR
    return np.sin(ph) * np.sin(np.pi*t/d)**0.7

def bird(buf, t0, amp):
    f = rng.uniform(2200, 4200)
    for k in range(int(rng.integers(2, 6))):
        up = rng.random() < 0.5
        place(buf, amp*chirp(f, f*(1.25 if up else 0.8), 0.07 + rng.random()*0.06), t0 + k*0.11)

def kick():
    t = tt(0.25); f = 45 + 90*np.exp(-t*28)
    return np.sin(2*np.pi*np.cumsum(f)/SR) * np.exp(-t*12)

def hat(d=0.05):
    t = tt(d); n = rng.standard_normal(len(t))
    n = np.diff(n, prepend=0)  # грубый high-pass
    return n * np.exp(-t*70)

def lead(f, d=0.2):
    t = tt(d); sq = np.sign(np.sin(2*np.pi*f*t)) * 0.5 + 0.5*np.sign(np.sin(2*np.pi*f*2*t + 0.4)) * 0.3
    return sq * np.exp(-t*9) * np.minimum(1, t/0.002)

def midi(n): return 440.0 * 2 ** ((n - 69) / 12)

def save(name, buf, peak):
    buf = buf / (np.max(np.abs(buf)) + 1e-9) * peak
    pcm = (buf * 32767).astype('<i2')
    with wave.open(os.path.join(OUT, name + '.wav'), 'wb') as w:
        w.setnchannels(1); w.setsampwidth(2); w.setframerate(SR); w.writeframes(pcm.tobytes())
    print(name, round(len(buf)/SR, 1), 'с')

PENT = [72, 74, 76, 79, 81, 84]          # до-мажорная пентатоника
PROG = [(57, [57, 60, 64, 67]), (53, [53, 57, 60, 65]), (48, [48, 52, 55, 60]), (55, [55, 59, 62, 67])]  # Am F C G

def bells_soft():
    L = 32.0; b = np.zeros(int(L*SR)); t = 0.0
    while t < L:
        place(b, 0.5*bell(midi(int(rng.choice(PENT))), 4.5, 1.1), t); t += rng.uniform(1.0, 2.2)
    for f in (48, 55): place(b, 0.18*pad(midi(f), L, 6.0), 0)
    save('bells_soft', b, 0.55)

def bells_main():
    L = 16.0; b = np.zeros(int(L*SR))
    for i in range(int(L/0.35)):
        n = PENT[i % len(PENT)] + (12 if i % 8 >= 6 else 0)
        place(b, 0.7*bell(midi(n), 2.0, 2.4), i*0.35)
        if i % 4 == 0: place(b, 0.5*bell(midi(60 if (i//4) % 2 == 0 else 55), 2.0, 2.0), i*0.35)
    save('bells_main', b, 0.9)

def piano(bpm, L, vol, octave, bass):
    beat = 60.0/bpm; b = np.zeros(int(L*SR)); chord_len = 4*beat; t = 0.0; i = 0
    while t < L - 1e-6:
        root, ch = PROG[i % 4]
        for k in range(8):
            n = ch[[0, 1, 2, 3, 2, 1, 3, 2][k]] + octave
            place(b, vol*pluck(midi(n), 1.4), t + k*beat/2)
        if bass:
            for k in range(4): place(b, 0.9*pluck(midi(root - 12), 0.6), t + k*beat)
        t += chord_len; i += 1
    return b

def piano_soft(): save('piano_soft', piano(60, 32.0, 0.5, 0, False), 0.55)
def piano_main(): save('piano_main', piano(132, 29.0909, 0.7, 12, True), 0.9)

def birds_soft():
    L = 32.0; b = np.zeros(int(L*SR))
    for f in (48, 52, 55): place(b, 0.22*pad(midi(f), L, 6.0), 0)
    t = 0.5
    while t < L - 1: bird(b, t, 0.28); t += rng.uniform(1.4, 4.0)
    save('birds_soft', b, 0.55)

def birds_main():
    L = 16.0; b = np.zeros(int(L*SR))
    t = 0.2
    while t < L - 1: bird(b, t, 0.45); t += rng.uniform(0.35, 1.0)
    for i in range(int(L/0.5)): place(b, 0.5*bell(midi(PENT[(i*2) % 6]), 1.5, 2.8), i*0.5)
    save('birds_main', b, 0.9)

def beat_soft():
    bpm = 90; beat = 60/bpm; L = 32*beat*1.0; b = np.zeros(int(L*SR))
    for f in (45, 52, 57): place(b, 0.2*pad(midi(f), L, 3.0), 0)
    for i in range(int(L/beat*2)): place(b, 0.12*hat(), i*beat/2 + beat/4)
    for i in range(int(L/beat/2)): place(b, 0.35*pluck(midi(57 + [0, 3, 7, 3][i % 4]), 1.0), i*beat*2)
    save('beat_soft', b, 0.55)

def beat_main():
    bpm = 128; beat = 60/bpm; L = 32*beat; b = np.zeros(int(L*SR))
    bassline = [45, 45, 48, 45, 43, 43, 47, 50]
    arp = [69, 72, 76, 72, 67, 71, 74, 71]
    for i in range(32):
        place(b, 0.9*kick(), i*beat)
        place(b, 0.25*hat(), i*beat + beat/2)
        place(b, 0.6*pluck(midi(bassline[(i//2) % 8]), 0.5), i*beat)
    for i in range(64):
        place(b, 0.3*lead(midi(arp[i % 8] + (12 if (i // 16) % 2 else 0)), 0.18), i*beat/2)
    save('beat_main', b, 0.9)

if __name__ == '__main__':
    os.makedirs(OUT, exist_ok=True)
    for fn in (bells_soft, bells_main, piano_soft, piano_main, birds_soft, birds_main, beat_soft, beat_main): fn()
