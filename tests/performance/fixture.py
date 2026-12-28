from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from collections import Counter
import socket
import sys
clip = Path(sys.argv[1]).read_bytes()
# Change only the ISO 639 descriptor and checksum of the fixture's audio stream.
# The audio samples remain synthetic, so this tests metadata rather than speech.
def language_clip(tag):
    pmt = bytes.fromhex('02b0170001c10000e100f0001be100f0000fe101f0002f44b99b')
    payload = bytearray(pmt[:-4])
    payload[2] += 6
    payload[-1] = 6
    payload.extend(b'\x0a\x04' + tag + b'\x00')
    crc = 0xffffffff
    for byte in payload:
        crc ^= byte << 24
        for _ in range(8):
            crc = ((crc << 1) ^ (0x04c11db7 if crc & 0x80000000 else 0)) & 0xffffffff
    return clip.replace(pmt + b'\xff'*6, bytes(payload) + crc.to_bytes(4,'big'))
audio348 = {f'/{lang}.ts': language_clip(lang.encode()) for lang in ('eng','spa')}
manifest = ('#EXTM3U\n#EXT-X-VERSION:3\n#EXT-X-TARGETDURATION:3\n#EXT-X-MEDIA-SEQUENCE:0\n' +
            '#EXT-X-DISCONTINUITY\n#EXTINF:3,\nclip.ts\n' * 100 + '#EXT-X-ENDLIST\n').encode()
rows = []
for number in range(1, 2401):
    group = "Las Vegas Local" if number % 80 == 0 else "Test Group " + str(number % 40)
    name = "KLAS 8 CBS Las Vegas " + str(number) if number % 80 == 0 else "Fixture Station " + str(number)
    rows.append(f'#EXTINF:-1 group-title="{group}",{name}\nlarge/{number}/index.m3u8\n')
catalog = ('#EXTM3U\n' + ''.join(rows)).encode()
class Fixture(BaseHTTPRequestHandler):
    wire_down = False
    stale_segment = False
    rotated = False
    paused = set()
    rejected = Counter()
    manifests = Counter()
    def do_GET(self):
        command, _, channel = self.path.lstrip('/').partition('/')
        if command == 'wire':
            Fixture.wire_down = channel == 'drop'
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b'ok')
            return
        if self.wire_down and self.path in ('/wire.m3u8','/wire-segment.ts'):
            self.rejected['wire-loss'] += 1
            self.close_connection = True
            try:
                self.connection.shutdown(socket.SHUT_RDWR)
            except OSError:
                pass
            self.connection.close()
            return
        if self.path == '/segment-reset':
            Fixture.stale_segment = True
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b'ok')
            return
        if self.path == '/expired-fragment.ts':
            self.rejected['expired-segment'] += 1
            Fixture.stale_segment = False
            self.send_error(404)
            return
        if command == 'rotate':
            Fixture.rotated = channel == 'on'
            self.send_response(200)
            self.end_headers()
            self.wfile.write(b'ok')
            return
        if self.path == '/retired.m3u8' and self.rotated:
            self.rejected['retired'] += 1
            self.send_error(404)
            return
        if command=='count':
            self.send_response(200);self.end_headers();self.wfile.write(str(self.manifests[channel]).encode());return
        if command in ('pause', 'resume','rejected'):
            if command == 'pause':
                self.paused.add(channel)
            elif command == 'resume':
                self.paused.discard(channel)
            self.send_response(200)
            self.end_headers()
            self.wfile.write(str(self.rejected[channel]).encode())
            return
        key = self.path.lstrip('/').split('.')[0]
        if key in self.paused:
            self.rejected[key] += 1
            self.send_error(503)
            return
        if self.path == '/direct.ts':
            # Live HTTP MPEG-TS has no advertised length. A fixed fixture is paced
            # identically on both clients and stays open through the sample.
            import time
            self.send_response(200)
            self.send_header('Content-Type','video/mp2t')
            self.end_headers()
            try:
                for start in range(0, len(clip), 188*40):
                    self.wfile.write(clip[start:start+188*40])
                    self.wfile.flush()
                    time.sleep(.060)
                time.sleep(7)
            except (BrokenPipeError,ConnectionResetError):
                pass
            return
        if self.path == '/audio348':
            data = b'#EXTM3U\n#EXTINF:-1,Network A\neng.m3u8\n#EXTINF:-1,Network B\nspa.m3u8\n'
        elif self.path in ('/eng.m3u8','/spa.m3u8'):
            data = manifest.replace(b'clip.ts',self.path[1:4].encode()+b'.ts')
        elif self.path in audio348:
            data = audio348[self.path]
        elif self.path == '/ranked345':
            pairs = ['New England Patriots vs Buffalo Bills', 'Kansas City Chiefs vs New York Jets',
                     'Green Bay Packers vs Chicago Bears', 'Denver Broncos vs Las Vegas Raiders',
                     'Miami Dolphins vs Baltimore Ravens', 'Detroit Lions vs Minnesota Vikings']
            data = ('#EXTM3U\n' + ''.join(f'#EXTINF:-1 group-title="NFL",NFL | {pair}\n{i}.m3u8\n' for i, pair in enumerate(pairs,1))).encode()
        elif self.path == '/rapid-list':
            data = ('#EXTM3U\n' + ''.join(f'#EXTINF:-1 group-title="Tests",Fixture {i}\n{i}.m3u8\n' for i in range(1,6))
                    + '#EXTINF:-1 tvg-id="lab344" group-title="Tests",Studio HD\nhold.m3u8\n'
                    + '#EXTINF:-1 tvg-id="lab344" group-title="Tests",Studio FHD\nbackup.m3u8\n'
                    + '#EXTINF:-1 group-title="NFL",Test NFL\ndirect.ts\n').encode()
            # Mixed sport probe. The preferred NBA and NFL feeds appear after their alternatives.
            data = data.replace(b'group-title="Tests",Fixture 5', b'group-title="NBA",NBA League Pass 5 | Boston Celtics vs Los Angeles Lakers')
            data = data.replace(b'group-title="Tests",Fixture 1', b'group-title="NFL",NFL 1 | Kansas City Chiefs vs New York Jets')
            data = data.replace(b'group-title="Tests",Fixture 2', b'group-title="PPV",PPV 2 | Boston Celtics vs Los Angeles Lakers')
            data = data.replace(b'group-title="Tests",Fixture 3', b'group-title="NFL",NFL | New England Patriots vs Buffalo Bills')
            data = data.replace(b'group-title="Tests",Fixture 4', b'group-title="Entertainment",PPV 4 | Kansas City Chiefs vs New York Jets')
        elif self.path == '/hold.m3u8':
            # Two playable segments. The third stays pending beyond the recovery budget.
            parts = manifest.split(b'clip.ts', 3)
            data = b'clip.ts'.join(parts[:3]) + b'hold.ts' + parts[3]
        elif self.path == '/hold.ts':
            import time
            time.sleep(22)
            data = clip
        elif self.path == '/list':
            data = ('#EXTM3U\n' + ''.join(f'#EXTINF:-1 group-title="Tests",Fixture {i}\n{i}.m3u8\n' for i in range(1,6))).encode()
        elif self.path == '/wire-list':
            data = b'#EXTM3U\n#EXTINF:-1,Healthy fixture\n1.m3u8\n#EXTINF:-1,Interrupted fixture\nwire.m3u8\n'
        elif self.path == '/wire.m3u8':
            self.manifests['wire'] += 1
            data = manifest.replace(b'clip.ts', b'wire-segment.ts')
        elif self.path == '/wire-segment.ts':
            data = clip
        elif self.path == '/segment-list':
            data = b'#EXTM3U\n#EXTINF:-1,Healthy\n1.m3u8\n#EXTINF:-1,Affected\nrolling.m3u8\n'
        elif self.path == '/rolling.m3u8':
            self.manifests['rolling'] += 1
            data = manifest.replace(b'clip.ts', b'expired-fragment.ts') if self.stale_segment else manifest
        elif self.path in ('/repair-list', '/layout-list'):
            total = 2 if self.path == '/repair-list' else 12
            entries = []
            for i in range(1, total + 1):
                relative = f'{i}.m3u8'
                if self.path == '/repair-list' and i == 2:
                    relative = 'renewed.m3u8' if self.rotated else 'retired.m3u8'
                entries.append(f'#EXTINF:-1 tvg-id="sports-{i}" group-title="Sports",ESPN Fixture {i}\n{relative}\n')
            data = ('#EXTM3U\n' + ''.join(entries)).encode()
        elif self.path == '/catalog':
            data = catalog
        elif self.path.endswith('.m3u8'):
            self.manifests[key] += 1
            data = manifest
        elif self.path.endswith('/clip.ts'):
            data = clip
        else:
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header('Content-Length',str(len(data)))
        self.send_header('Content-Type','application/vnd.apple.mpegurl' if self.path.endswith('.m3u8') else 'application/octet-stream')
        self.end_headers()
        try:
            self.wfile.write(data)
        except (BrokenPipeError, ConnectionResetError):
            pass
    def log_message(self, fmt, *args):
        pass
port = int(sys.argv[2]) if len(sys.argv) > 2 else 18783
ThreadingHTTPServer(('127.0.0.1',port),Fixture).serve_forever()
