"""Exercise a disposable emulator pairing QR. No private URL, token, or certificate is written to the report."""
import subprocess,os,pathlib,time,urllib.parse,http.client,ssl,hashlib,json,socketserver,threading,shutil
out=pathlib.Path(os.environ['QA_OUTPUT']); qr=out/'active-qr-private.png'
for n in range(500):
    if qr.exists():break
    time.sleep(1)
else: raise SystemExit(2)
url=subprocess.check_output(['java','-cp',os.environ['ZXING'],str(pathlib.Path(__file__).with_name('DecodeQr.java')),str(qr)],text=True)
u=urllib.parse.urlsplit(url); qr.unlink()
class GuestRelay(socketserver.BaseRequestHandler):
    def handle(self):
        adb=subprocess.Popen(['adb','shell','-T','toybox','nc',u.hostname,str(u.port)],stdin=subprocess.PIPE,stdout=subprocess.PIPE,stderr=subprocess.DEVNULL)
        def incoming():
            try:
                while chunk:=self.request.recv(16384):
                    adb.stdin.write(chunk);adb.stdin.flush()
            except OSError:pass
            finally:
                try:adb.stdin.close()
                except OSError:pass
        threading.Thread(target=incoming,daemon=True).start()
        try:
            while chunk:=os.read(adb.stdout.fileno(),16384):self.request.sendall(chunk)
        except OSError:pass
        finally:adb.terminate()
class Server(socketserver.ThreadingTCPServer):
    allow_reuse_address=True;daemon_threads=True
server=Server(('127.0.0.1',0),GuestRelay)
threading.Thread(target=server.serve_forever,daemon=True).start()
def request(method,path,body=None,token=None):
    conn=http.client.HTTPSConnection('127.0.0.1',server.server_address[1],timeout=12,context=ssl._create_unverified_context())
    conn.connect();fp=hashlib.sha256(conn.sock.getpeercert(True)).hexdigest()
    assert fp==(out/'expected-fingerprint').read_text().lower().replace(':','')
    h={'Host':u.netloc,'Origin':'https://'+u.netloc,'Content-Type':'text/plain'}
    if token: h['X-Pair']=token
    conn.request(method,path,body,headers=h);r=conn.getresponse()
    try: data=r.read()
    except http.client.IncompleteRead as e: data=e.partial
    result=(r.status,data);conn.close();return result
page=request('GET','/');bad=request('POST','/send','https://example.org/manifest.json','invalid')
good=request('POST','/send','https://archive-addon.onrender.com/manifest.json',u.fragment)
(out/'phone-transfer.json').write_text(json.dumps({'phonePage':page[0],'hasUrlEntry':b'textarea' in page[1],'mismatchedToken':bad[0],'authorizedTransfer':good[0],'certificateMatched':True}))

