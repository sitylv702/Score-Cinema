"""Confirm the input patch levels independently of Android. No output measurement."""
import json
import subprocess
from pathlib import Path

fixtures = {
    "hdr10.mp4": ("yuv420p10le", "tv", [64, 504, 940]),
    "sdr-full.mp4": ("yuvj420p", "pc", [0, 128, 255]),
    "sdr-limited.mp4": ("yuv420p", "tv", [16, 125, 235]),
}
for filename, (pixel_format, signal_range, expected) in fixtures.items():
    path = Path(__file__).resolve().parent / "signals" / filename
    result = json.loads(subprocess.check_output([
        "ffprobe", "-loglevel", "error", "-select_streams", "v:0", "-show_streams",
        "-show_frames", "-of", "json", str(path),
    ]))
    frames = result["frames"]
    stream = result["streams"][0]
    assert len(frames) == 6 and (stream["width"], stream["height"]) == (320, 180)
    assert stream["color_range"] == signal_range
    # Older FFmpeg versions have a separate name for full-range 8-bit 4:2:0.
    if pixel_format == "yuvj420p" and stream["pix_fmt"] == "yuv420p":
        pixel_format = "yuv420p"
    assert stream["pix_fmt"] == pixel_format
    hdr = pixel_format == "yuv420p10le"
    bpp = 2 if hdr else 1
    raw = subprocess.check_output([
        "ffmpeg", "-loglevel", "error", "-threads", "1", "-i", str(path),
        "-pix_fmt", pixel_format, "-threads", "1", "-f", "rawvideo", "pipe:1",
    ])
    # Each 4:2:0 frame starts with the Y plane. Read the center of each patch.
    stride = 320 * 180 * 3 // 2
    assert len(raw) == len(frames) * stride * bpp
    for index in range(len(frames)):
        line = index * stride + 90 * 320
        samples = []
        for x in (53, 162, 263):
            offset = bpp * (line + x)
            samples.append(int.from_bytes(raw[offset:offset + bpp], "little"))
        assert samples == expected, (filename, index, samples)
    print(filename, len(frames), "frames", stream["profile"], pixel_format, signal_range, samples)
    if hdr:
        types = [data["side_data_type"] for data in frames[0]["side_data_list"]]
        assert "Mastering display metadata" in types and "Content light level metadata" in types
        print("HEVC frame 1 contains mastering display and content light level metadata")
