"""Makes the pieces of a converted video for servers.py: H.264 and silent AAC in MPEG-TS.

Every piece is 6 seconds long and shows its own number, so that a picture of the screen tells which one is
played. Each starts with an uncompressed picture, and the others say that nothing has changed.
"""

import functools

SECONDS, FRAMES, WIDTH, HEIGHT = 6, 25, 20, 12
FIRST_TIME = 900_000  # The real server starts at 10 seconds
SHAPES = [[int(row) for row in rows[:5]] for rows in (
    "75557", "26227", "71747", "71717", "55711", "74717", "74757", "71111", "75757", "75717")]
# One frame of silence, 48 kHz stereo
SILENCE = bytes((0xFF, 0xF1, 0x4C, 0x80, 0x01, 0xBF, 0xFC, 0x21, 0x10, 0x04, 0x60, 0x8C, 0x1C))


def golomb(value):
    bits = bin(value + 1)[2:]
    return "0" * (len(bits) - 1) + bits


def to_bytes(bits):
    """Fills up the last byte."""
    bits += "0" * (-len(bits) % 8)
    return int(bits, 2).to_bytes(len(bits) // 8, "big")


def unit(kind, payload):
    """Three zeros in a row would look like the start of the next unit."""
    output, zeros = bytearray((0, 0, 0, 1, kind)), 0
    for byte in payload:
        if zeros >= 2 and byte <= 3:
            output.append(3)
            zeros = 0
        output.append(byte)
        zeros = zeros + 1 if byte == 0 else 0
    return bytes(output)


START = unit(0x09, b"\xF0")
SETUP = (unit(0x67, b"\x42\xC0\x1E" + to_bytes(
    golomb(0) + golomb(0) + golomb(2) + golomb(1) + "0" + golomb(WIDTH - 1) + golomb(HEIGHT - 1) + "1" + "1" + "0"
    + "0" + "1")) + unit(0x68, to_bytes(golomb(0) * 2 + "00" + golomb(0) * 3 + "0" + "00" + golomb(0) * 3 + "100" + "1")))


def first_picture(number):
    """The number in white on a grey picture, each block of it is 16 pixels wide."""
    light = set()
    for place, digit in enumerate(f"{number:04d}"):
        for y, row in enumerate(SHAPES[int(digit)]):
            light |= {(2 + place * 4 + x, 3 + y) for x in range(3) if row & (4 >> x)}
    header = golomb(0) + golomb(7) + golomb(0) + "0000" + golomb(number % 2) + "00" + golomb(0) + golomb(1)
    output = bytearray(to_bytes(header + golomb(25)))
    for block in range(WIDTH * HEIGHT):
        if block:
            output += to_bytes(golomb(25))
        color = 235 if (block % WIDTH, block // WIDTH) in light else 60
        output += bytes((color,)) * 256 + b"\x80" * 128
    return START + SETUP + unit(0x65, output + b"\x80")


def same_picture(frame):
    return START + unit(0x41, to_bytes(
        golomb(0) + golomb(5) + golomb(0) + f"{frame % 16:04b}" + "000" + golomb(0) + golomb(1)
        + golomb(WIDTH * HEIGHT) + "1"))


def crc(data):
    value = 0xFFFFFFFF
    for byte in data:
        value ^= byte << 24
        for _ in range(8):
            value = (value << 1 ^ (0x04C11DB7 if value & 0x80000000 else 0)) & 0xFFFFFFFF
    return value.to_bytes(4, "big")


def table(pid, content):
    section = content + crc(content)
    return bytes((0x47, 0x40 | pid >> 8, pid & 0xFF, 0x10, 0)) + section + b"\xFF" * (183 - len(section))


TABLES = (table(0, bytes((0, 0xB0, 13, 0, 1, 0xC1, 0, 0, 0, 1, 0xF0, 0)))
          + table(0x1000, bytes((2, 0xB0, 23, 0, 1, 0xC1, 0, 0, 0xE1, 0, 0xF0, 0, 0x1B, 0xE1, 0, 0xF0, 0,
                                 0x0F, 0xE1, 1, 0xF0, 0))))


def packets(pid, stream, time, data, counter):
    """One picture or a bit of sound, with the time when it has to be played."""
    stamp = (0x21 | time >> 29 & 0xE, time >> 22 & 0xFF, time >> 14 & 0xFF | 1, time >> 7 & 0xFF, time << 1 & 0xFF | 1)
    size = 0 if stream == 0xE0 else len(data) + 8
    data = bytes((0, 0, 1, stream, size >> 8, size & 0xFF, 0x80, 0x80, 5, *stamp)) + data
    clock = b"\x10" + (time - 9000 << 15 | 0x7E00).to_bytes(6, "big") if stream == 0xE0 else b""
    output, is_first = bytearray(), True
    while data:
        extra = clock if is_first else b""
        if extra or len(data) < 184:
            room = 183 - len(extra)
            part, filling = data[:room], room - len(data[:room])
            flags = extra or (b"\0" if filling else b"")
            filling -= len(flags) - len(extra)
            field = bytes((len(flags) + filling,)) + flags + b"\xFF" * filling
        else:
            part, field = data[:184], b""
        data = data[len(part):]
        output += bytes((0x47, (0x40 if is_first else 0) | pid >> 8, pid & 0xFF,
                         (0x30 if field else 0x10) | next(counter) % 16)) + field + part
        is_first = False
    return output


def count():
    number = 0
    while True:
        yield number
        number += 1


@functools.lru_cache(8)
def piece(number, seconds=SECONDS):
    """[seconds] is less for the last one."""
    start = number * SECONDS
    output, video, audio = bytearray(TABLES), count(), count()
    sound = -(-start * 48_000 // 1024)
    for frame in range(round(seconds * FRAMES)):
        picture = first_picture(number) if frame == 0 else same_picture(frame)
        output += packets(0x100, 0xE0, FIRST_TIME + (start * FRAMES + frame) * 90_000 // FRAMES, picture, video)
        until = start + (frame + 1) / FRAMES
        frames = 0
        while (sound + frames) * 1024 / 48_000 < until:
            frames += 1
        if frames:
            output += packets(0x101, 0xC0, FIRST_TIME + sound * 1024 * 90_000 // 48_000, SILENCE * frames, audio)
            sound += frames
    return bytes(output)
