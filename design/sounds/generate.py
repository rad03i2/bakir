#!/usr/bin/env python3
"""
مولّد أصوات «المخزن» (تطبيق ويندوز وأندرويد يتشاركان الملفات نفسها).

كل الأصوات مولَّدة برمجياً (توليف جمعي/تضمين ترددي + صدى خفيف) فلا حقوق ولا مصادر خارجية، وتُنتَج بجودة عالية:
48 كيلوهرتز، 16 بت، أحادية القناة، ذروة مضبوطة لكل صوت، بداية ونهاية ناعمتان (بلا طقطقة)، وتشويش تدريجي (dither) عند التكميم.

الهوية الصوتية «رسمية وهادئة»: كل النغمات من سلّم ري ماجور (D major) فتنسجم إن تتابعت (نقر ← نجاح ← إشعار)،
بجرس زجاجي/مطرقي دافئ يشبه تطبيقات المصارف: بلا نغمات 8‑بت ولا أبواق حادة. النقرات المتكررة خافتة وقصيرة جداً،
والنتائج (نجاح/إضافة/دفعة) أوضح، والتنبيهات أعلى قليلاً.

التشغيل:  python3 design/sounds/generate.py            → يكتب design/sounds/wav/*.wav + تقرير القياسات ثم ينسخها إلى التطبيقين:
              أندرويد : mobile/app/src/main/res/raw/snd_<اسم>.wav        (SoundPool + صوت قناة الإشعارات)
              ويندوز  : desktop/src/Makhzan.App/Assets/Sounds/<اسم>.wav  (مورد مضمَّن، يُشغَّل عبر winmm)
          python3 design/sounds/generate.py --check    → يتحقق أن الملفات المكتوبة مطابقة لما يولّده الكود الآن
المتطلبات: numpy فقط. أي تعديل على الأصوات (نغمة، مدة) يلزمه تحديث SoundCue في Kotlin وC# (يفحصه اختبار المدة).
"""
from __future__ import annotations

import argparse
import math
import os
import struct
import sys
import wave

import numpy as np

SR = 48_000
HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, "wav")
ROOT = os.path.dirname(os.path.dirname(HERE))
ANDROID_RAW = os.path.join(ROOT, "mobile/app/src/main/res/raw")
DESKTOP_SOUNDS = os.path.join(ROOT, "desktop/src/Makhzan.App/Assets/Sounds")

# ---------------------------------------------------------------- سلّم ري ماجور (هرتز)
NOTE = {
    "D3": 146.83, "A3": 220.00, "B3": 246.94, "D4": 293.66, "E4": 329.63, "F#4": 369.99, "G4": 392.00, "A4": 440.00,
    "B4": 493.88, "C#5": 554.37, "D5": 587.33, "E5": 659.25, "F#5": 739.99, "G5": 783.99, "A5": 880.00, "B5": 987.77,
    "D6": 1174.66, "E6": 1318.51, "F#6": 1479.98, "A6": 1760.00,
}


def n(name: str) -> float:
    return NOTE[name]


# ---------------------------------------------------------------- أدوات أساسية
def tt(dur: float) -> np.ndarray:
    return np.arange(int(round(dur * SR))) / SR


def smooth_attack(t: np.ndarray, attack: float) -> np.ndarray:
    a = np.clip(t / max(attack, 1e-4), 0.0, 1.0)
    return a * a * (3 - 2 * a)  # smoothstep: بلا طقطقة في البداية


def place(buf: np.ndarray, sig: np.ndarray, at: float, gain: float = 1.0) -> None:
    """يضيف إشارة إلى المخزن عند زمن معيّن (ثوانٍ)."""
    i = int(round(at * SR))
    if i >= len(buf):
        return
    j = min(len(buf), i + len(sig))
    buf[i:j] += sig[: j - i] * gain


def blank(dur: float) -> np.ndarray:
    return np.zeros(int(round(dur * SR)))


def mallet(freq: float, dur: float, tau: float = 0.18, bright: float = 1.0, ratios=(1.0, 3.99, 9.92), amps=(1.0, 0.30, 0.10), attack: float = 0.0015) -> np.ndarray:
    """نغمة مطرقية (مثل ماريمبا/فيبرافون): جزئيات غير توافقية تخبو الأعلى منها أسرع."""
    t = tt(dur)
    y = np.zeros_like(t)
    for r, a in zip(ratios, amps):
        f = freq * r
        if f > 0.45 * SR:
            continue
        y += (a * (bright if r > 1 else 1.0)) * np.sin(2 * np.pi * f * t) * np.exp(-t / (tau / (r ** 0.65)))
    return y * smooth_attack(t, attack)


def tine(freq: float, dur: float, tau: float = 0.30, index: float = 1.4, idx_tau: float = 0.10, ratio: float = 1.0, ping: float = 0.10) -> np.ndarray:
    """نغمة «بيانو كهربائي» بتضمين ترددي ناعم: دافئة، مع نقرة معدنية صغيرة في الأول (tine)."""
    t = tt(dur)
    mod = index * np.exp(-t / idx_tau)
    y = np.sin(2 * np.pi * freq * t + mod * np.sin(2 * np.pi * freq * ratio * t))
    y += ping * np.sin(2 * np.pi * freq * 7.0 * t) * np.exp(-t / 0.014)
    return y * np.exp(-t / tau) * smooth_attack(t, 0.002)


def bell(freq: float, dur: float, tau: float = 0.45) -> np.ndarray:
    """جرس زجاجي: جزئيات غير توافقية (نسب الجرس المعدني)، العليا تخبو أسرع."""
    ratios = (1.0, 2.756, 5.404, 8.933)
    amps = (1.0, 0.45, 0.22, 0.09)
    t = tt(dur)
    y = np.zeros_like(t)
    for r, a in zip(ratios, amps):
        f = freq * r
        if f > 0.45 * SR:
            continue
        y += a * np.sin(2 * np.pi * f * t) * np.exp(-t / (tau / (r ** 0.55)))
    return y * smooth_attack(t, 0.0012)


def svf_bandpass(x: np.ndarray, centers: np.ndarray, q: float) -> np.ndarray:
    """مرشّح تمرير نطاقي (State‑Variable) بتردد مركزي متغيّر لكل عيّنة."""
    low = band = 0.0
    out = np.zeros_like(x)
    damp = 1.0 / q
    for i in range(len(x)):
        f = 2.0 * math.sin(math.pi * float(centers[i]) / SR)
        low += f * band
        high = x[i] - low - damp * band
        band += f * high
        out[i] = band
    return out


def swish(dur: float, f0: float, f1: float, q: float = 2.2, seed: int = 1, shape: float = 1.0) -> np.ndarray:
    """«همسة هواء» ناعمة: ضجيج مرشَّح بتردد يصعد/يهبط. ظرف بداية/نهاية جرسيّ."""
    rng = np.random.default_rng(seed)
    t = tt(dur)
    x = rng.standard_normal(len(t))
    k = (t / dur) ** shape
    centers = np.exp(np.log(f0) + (np.log(f1) - np.log(f0)) * k)
    y = svf_bandpass(x, centers, q)
    env = np.sin(np.pi * np.clip(t / dur, 0, 1)) ** 1.6
    return y * env


def click_grain(freq: float, dur: float = 0.06, tau: float = 0.008, noise: float = 0.5, seed: int = 3, body: float = 0.0) -> np.ndarray:
    """نقرة خشبية ناعمة: ضجيج قصير مرشَّح + نغمة هابطة سريعة، وجسم منخفض اختياري."""
    rng = np.random.default_rng(seed)
    t = tt(dur)
    burst = rng.standard_normal(len(t)) * np.exp(-t / 0.0016)
    burst = svf_bandpass(burst, np.full(len(t), freq * 1.6), 1.4)
    sweep = np.sin(2 * np.pi * (freq * (1 + 0.16 * np.exp(-t / 0.006))) * t) * np.exp(-t / tau)
    y = noise * burst * 0.55 + sweep
    if body:
        y += body * np.sin(2 * np.pi * freq * 0.45 * t) * np.exp(-t / (tau * 2.2))
    return y * smooth_attack(t, 0.0006)


def reverb(x: np.ndarray, rt60: float = 0.45, wet: float = 0.14, predelay: float = 0.007, damp_hz: float = 5200.0, tail: float = 0.0, seed: int = 11) -> np.ndarray:
    """صدى غرفة صغيرة ناعم (استجابة نبضية اصطناعية مُخمَّدة الترددات العالية)."""
    rng = np.random.default_rng(seed)
    m = int(SR * (rt60 * 1.1))
    t = np.arange(m) / SR
    ir = rng.standard_normal(m) * np.exp(-6.91 * t / rt60)
    # تخميد الترددات العالية تدريجياً (مرشّح قطب واحد)
    a = math.exp(-2 * math.pi * damp_hz / SR)
    out = np.empty_like(ir)
    s = 0.0
    for i in range(m):
        s = (1 - a) * ir[i] + a * s
        out[i] = s
    ir = out
    pd = int(predelay * SR)
    ir = np.concatenate([np.zeros(pd), ir])
    ir /= np.sqrt(np.sum(ir ** 2)) + 1e-12
    total = len(x) + int(tail * SR) + len(ir)
    size = 1 << (total - 1).bit_length()
    X = np.fft.rfft(np.pad(x, (0, size - len(x))))
    H = np.fft.rfft(np.pad(ir, (0, size - len(ir))))
    w = np.fft.irfft(X * H, size)[: len(x) + int(tail * SR) + int(0.05 * SR)]
    y = np.pad(x, (0, len(w) - len(x)))
    return (1 - wet) * y + wet * w * (np.sqrt(np.sum(x ** 2)) / (np.sqrt(np.sum(w ** 2)) + 1e-12)) * 1.0


# ---------------------------------------------------------------- سلسلة التجهيز النهائية
def one_pole_lp(x: np.ndarray, hz: float) -> np.ndarray:
    a = math.exp(-2 * math.pi * hz / SR)
    y = np.empty_like(x)
    s = 0.0
    for i in range(len(x)):
        s = (1 - a) * x[i] + a * s
        y[i] = s
    return y


def dc_block(x: np.ndarray, hz: float = 28.0) -> np.ndarray:
    return x - one_pole_lp(x, hz)


def master(x: np.ndarray, peak_db: float, lp_hz: float = 11_000.0, fade_out: float = 0.012, fade_in: float = 0.0008) -> np.ndarray:
    x = dc_block(x)
    x = one_pole_lp(x, lp_hz)  # دفء: لا بريق حاد فوق ~11 كيلوهرتز
    # تشبّع ناعم يقصّ الذرى المنفردة دون تشويه الجسم
    pk = np.max(np.abs(x)) + 1e-12
    x = np.tanh(x / pk * 1.15) / np.tanh(1.15)
    x = x / (np.max(np.abs(x)) + 1e-12)
    nfo = min(len(x), int(fade_out * SR))
    if nfo:
        x[-nfo:] *= np.cos(np.linspace(0, np.pi / 2, nfo)) ** 2
    nfi = min(len(x), int(fade_in * SR))
    if nfi:
        x[:nfi] *= np.sin(np.linspace(0, np.pi / 2, nfi)) ** 2
    return x * (10 ** (peak_db / 20))


def quantize(x: np.ndarray, seed: int) -> np.ndarray:
    rng = np.random.default_rng(seed)
    dither = (rng.random(len(x)) - rng.random(len(x))) / 32768.0  # TPDF ±1 LSB
    return np.clip(np.round((x + dither) * 32767.0), -32768, 32767).astype("<i2")


# ---------------------------------------------------------------- الأصوات
def s_tap() -> np.ndarray:
    return click_grain(1500, dur=0.055, tau=0.007, noise=0.6, seed=3, body=0.35)


def s_select() -> np.ndarray:
    return click_grain(2200, dur=0.07, tau=0.010, noise=0.35, seed=4, body=0.0) + 0.45 * mallet(n("A6"), 0.07, tau=0.02, ratios=(1.0, 2.0), amps=(1.0, 0.2))


def s_tab() -> np.ndarray:
    b = blank(0.16)
    place(b, mallet(n("D5"), 0.16, tau=0.05, ratios=(1.0, 3.99), amps=(1.0, 0.22)), 0.0, 1.0)
    place(b, click_grain(1700, 0.04, 0.005, 0.5, 5), 0.0, 0.35)
    return b


def s_open() -> np.ndarray:
    b = blank(0.2)
    place(b, swish(0.14, 700, 2800, q=2.0, seed=6, shape=1.0), 0.0, 0.55)
    place(b, mallet(n("D5"), 0.14, tau=0.05, ratios=(1.0, 3.99), amps=(1.0, 0.2)), 0.07, 0.40)
    return b


def s_close() -> np.ndarray:
    b = blank(0.18)
    place(b, swish(0.12, 2500, 650, q=2.0, seed=7, shape=1.0), 0.0, 0.48)
    place(b, mallet(n("A4"), 0.12, tau=0.045, ratios=(1.0, 3.99), amps=(1.0, 0.2)), 0.02, 0.32)
    return b


def s_on() -> np.ndarray:
    b = blank(0.14)
    place(b, tine(n("E5"), 0.09, tau=0.03, index=0.9, idx_tau=0.02), 0.0, 0.8)
    place(b, tine(n("A5"), 0.10, tau=0.04, index=0.9, idx_tau=0.02), 0.05, 1.0)
    return b


def s_off() -> np.ndarray:
    b = blank(0.14)
    place(b, tine(n("A5"), 0.09, tau=0.03, index=0.9, idx_tau=0.02), 0.0, 0.7)
    place(b, tine(n("E5"), 0.10, tau=0.04, index=0.9, idx_tau=0.02), 0.05, 0.85)
    return b


def s_success() -> np.ndarray:
    b = blank(0.8)
    place(b, tine(n("D5"), 0.55, tau=0.20, index=1.3, idx_tau=0.09), 0.0, 0.75)
    place(b, tine(n("A5"), 0.70, tau=0.28, index=1.2, idx_tau=0.10), 0.115, 1.0)
    place(b, mallet(n("D6"), 0.35, tau=0.12, ratios=(1.0, 2.0), amps=(1.0, 0.15)), 0.115, 0.20)
    return reverb(b, rt60=0.5, wet=0.16, tail=0.12)


def s_add() -> np.ndarray:
    b = blank(0.7)
    for i, (note, g) in enumerate((("D5", 0.7), ("F#5", 0.8), ("A5", 1.0))):
        place(b, tine(n(note), 0.45 if i == 2 else 0.2, tau=0.22 if i == 2 else 0.08, index=1.2, idx_tau=0.07), 0.065 * i, g)
    place(b, mallet(n("D6"), 0.3, tau=0.10, ratios=(1.0, 2.0), amps=(1.0, 0.12)), 0.13, 0.18)
    return reverb(b, rt60=0.42, wet=0.15, tail=0.1)


def s_payment() -> np.ndarray:
    b = blank(0.9)
    place(b, np.sin(2 * np.pi * n("D3") * tt(0.12)) * np.exp(-tt(0.12) / 0.03) * smooth_attack(tt(0.12), 0.003), 0.0, 0.5)  # ثقل خفيف
    place(b, bell(n("A5"), 0.6, tau=0.28), 0.0, 0.85)
    place(b, bell(n("E6"), 0.7, tau=0.34), 0.085, 1.0)
    return reverb(b, rt60=0.55, wet=0.17, tail=0.15)


def s_delete() -> np.ndarray:
    b = blank(0.32)
    # جزئيات إضافية (×2 و×4) كي يُسمع على مكبّرات الهواتف الصغيرة التي تضعف تحت ~300 هرتز
    place(b, mallet(n("A4"), 0.14, tau=0.05, ratios=(1.0, 2.0, 3.99), amps=(1.0, 0.55, 0.22)), 0.0, 0.8)
    place(b, mallet(n("D4"), 0.20, tau=0.07, ratios=(1.0, 2.0, 3.99), amps=(1.0, 0.65, 0.25)), 0.075, 1.0)
    place(b, swish(0.18, 1600, 380, q=1.8, seed=8, shape=1.2), 0.0, 0.30)
    return b


def s_error() -> np.ndarray:
    def soft_saw(freq: float, dur: float) -> np.ndarray:
        t = tt(dur)
        y = np.zeros_like(t)
        for k in range(1, 7):
            y += np.sin(2 * np.pi * freq * k * t) / k
        return y * np.exp(-t / 0.09) * smooth_attack(t, 0.004)

    b = blank(0.45)
    place(b, soft_saw(n("F#4"), 0.2), 0.0, 0.85)
    place(b, soft_saw(n("D4"), 0.28), 0.14, 1.0)
    return one_pole_lp(b, 1800.0)


def s_warning() -> np.ndarray:
    b = blank(0.34)
    place(b, tine(n("B4"), 0.14, tau=0.06, index=1.7, idx_tau=0.05), 0.0, 0.9)
    place(b, tine(n("B4"), 0.18, tau=0.08, index=1.7, idx_tau=0.05), 0.11, 1.0)
    return b


def s_notify() -> np.ndarray:
    b = blank(1.5)
    place(b, tine(n("F#5"), 0.6, tau=0.20, index=1.2, idx_tau=0.09), 0.0, 0.8)
    place(b, tine(n("A5"), 0.7, tau=0.24, index=1.2, idx_tau=0.09), 0.125, 0.9)
    place(b, tine(n("D6"), 1.2, tau=0.38, index=1.1, idx_tau=0.10), 0.25, 1.0)
    place(b, bell(n("D6") * 2, 0.8, tau=0.20), 0.25, 0.10)
    return reverb(b, rt60=0.75, wet=0.20, tail=0.2)


def s_refresh() -> np.ndarray:
    b = blank(0.22)
    place(b, swish(0.12, 450, 2000, q=2.0, seed=9, shape=0.9), 0.0, 0.50)
    place(b, mallet(n("A5"), 0.14, tau=0.05, ratios=(1.0, 3.99), amps=(1.0, 0.2)), 0.07, 0.55)
    return b


def s_synced() -> np.ndarray:
    b = blank(0.4)
    place(b, mallet(n("A5"), 0.22, tau=0.07, ratios=(1.0, 3.99), amps=(1.0, 0.18)), 0.0, 0.75)
    place(b, mallet(n("D6"), 0.30, tau=0.10, ratios=(1.0, 3.99), amps=(1.0, 0.16)), 0.075, 1.0)
    return reverb(b, rt60=0.35, wet=0.12, tail=0.05)


def s_welcome() -> np.ndarray:
    b = blank(1.7)
    for i, note in enumerate(("D5", "F#5", "A5")):
        place(b, tine(n(note), 0.5, tau=0.16, index=1.2, idx_tau=0.08), 0.115 * i, 0.75 + 0.1 * i)
    place(b, tine(n("D6"), 1.3, tau=0.42, index=1.1, idx_tau=0.10), 0.345, 1.0)
    place(b, bell(n("A6"), 0.9, tau=0.30), 0.345, 0.14)
    return reverb(b, rt60=0.9, wet=0.22, tail=0.25)


def s_logout() -> np.ndarray:
    b = blank(0.9)
    for i, note in enumerate(("D6", "A5", "F#5", "D5")):
        place(b, tine(n(note), 0.35 if i == 3 else 0.2, tau=0.16 if i == 3 else 0.07, index=1.0, idx_tau=0.07), 0.085 * i, 1.0 - 0.1 * i)
    return reverb(b, rt60=0.5, wet=0.12, tail=0.1)


# الاسم → (دالة التوليد، ذروة dBFS، مرشّح قطع علوي). أسماء الملفات = الأسماء هنا (تطابق SoundCue في C# وKotlin).
SOUNDS: dict[str, tuple] = {
    "tap": (s_tap, -13.0, 9000.0),
    "select": (s_select, -12.5, 9500.0),
    "tab": (s_tab, -12.0, 9000.0),
    "open": (s_open, -12.0, 8500.0),
    "close": (s_close, -13.0, 8000.0),
    "on": (s_on, -11.0, 9500.0),
    "off": (s_off, -12.5, 9500.0),
    "success": (s_success, -6.5, 11000.0),
    "add": (s_add, -6.5, 11000.0),
    "payment": (s_payment, -6.0, 11000.0),
    "delete": (s_delete, -9.0, 8000.0),
    "error": (s_error, -8.5, 6000.0),
    "warning": (s_warning, -9.0, 8000.0),
    "notify": (s_notify, -3.5, 11000.0),
    "refresh": (s_refresh, -11.0, 8500.0),
    "synced": (s_synced, -10.0, 10000.0),
    "welcome": (s_welcome, -5.5, 11000.0),
    "logout": (s_logout, -9.5, 10000.0),
}


def render(name: str) -> np.ndarray:
    fn, peak_db, lp = SOUNDS[name]
    seed = sum(ord(c) for c in name)
    return quantize(master(fn(), peak_db, lp_hz=lp), seed)


def wav_bytes(pcm: np.ndarray) -> bytes:
    import io

    buf = io.BytesIO()
    with wave.open(buf, "wb") as w:
        w.setnchannels(1)
        w.setsampwidth(2)
        w.setframerate(SR)
        w.writeframes(pcm.tobytes())
    return buf.getvalue()


def stats(pcm: np.ndarray) -> str:
    x = pcm.astype(np.float64) / 32768.0
    peak = 20 * math.log10(np.max(np.abs(x)) + 1e-12)
    rms = 20 * math.log10(math.sqrt(np.mean(x ** 2)) + 1e-12)
    return f"{len(x) / SR * 1000:6.0f} ms  peak {peak:6.1f} dBFS  rms {rms:6.1f} dBFS"


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true", help="تحقق أن الملفات الحالية مطابقة لما يولّده الكود")
    ap.add_argument("--only", nargs="*", help="أسماء محددة فقط")
    ap.add_argument("--no-install", action="store_true", help="لا تنسخ الملفات إلى التطبيقين")
    args = ap.parse_args()
    os.makedirs(OUT, exist_ok=True)
    names = args.only or list(SOUNDS)
    bad = 0
    for name in names:
        pcm = render(name)
        data = wav_bytes(pcm)
        path = os.path.join(OUT, f"{name}.wav")
        if args.check:
            same = os.path.exists(path) and open(path, "rb").read() == data
            print(("OK   " if same else "DIFF ") + name)
            bad += 0 if same else 1
        else:
            with open(path, "wb") as f:
                f.write(data)
            print(f"{name:8s} {stats(pcm)}")
            if not args.no_install:
                os.makedirs(ANDROID_RAW, exist_ok=True)
                os.makedirs(DESKTOP_SOUNDS, exist_ok=True)
                with open(os.path.join(ANDROID_RAW, f"snd_{name}.wav"), "wb") as f:
                    f.write(data)
                with open(os.path.join(DESKTOP_SOUNDS, f"{name}.wav"), "wb") as f:
                    f.write(data)
    return 1 if bad else 0


if __name__ == "__main__":
    sys.exit(main())
