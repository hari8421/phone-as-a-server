"""Integration checks for the shared production portal. All network traffic stays on loopback."""
from concurrent.futures import ThreadPoolExecutor
import http.client
import json
import os
from pathlib import Path
import ssl
import subprocess
import sys
import urllib.parse

scratch = Path(sys.argv[1])
folder = scratch / 'files'
content = bytes(range(256))*4096
(folder/'test.mp4').write_bytes(content)
(folder/'timer.html').write_text('<script>document.body.textContent="Ready"</script>')
server = subprocess.Popen(['java', '-cp', str(scratch)+os.pathsep+os.environ['JSON_JAR'],
    'dev.homeos.TestHost', str(scratch/'test.p12'), str(folder)], stdout=subprocess.PIPE,
    stdin=subprocess.PIPE, text=True)
try:
    host, pin = server.stdout.readline().split()
    context = ssl._create_unverified_context()  # Ephemeral test certificate, loopback only.
    cookie = ''
    def call(method, path, status, body=None, headers=None):
        con = http.client.HTTPSConnection(host, context=context, timeout=5)
        h = {'Cookie': cookie, 'X-HomeOS': '1', **(headers or {})}
        con.request(method, path, body, h)
        r = con.getresponse()
        data = r.read()
        assert r.status == status, (path, r.status, data[:100])
        con.close()
        return r, data

    call('GET','/',200)
    for asset in ('/players.js','/players.css'):
        assert call('GET', asset, 200)[1] == Path('app/src/main/assets'+asset).read_bytes()
    call('GET','/api/state',401)
    call('GET','/file/dGVzdC5tcDQ',401)
    call('GET','/api/state',400,headers={'Host':'example.invalid'})
    code = json.dumps({'code':pin})
    call('POST','/pair',403,code,{'Origin':'https://untrusted.invalid'})
    call('POST','/pair',403,code,{'X-HomeOS':'0'})
    call('POST','/pair',401,'{}')
    r,_ = call('POST','/pair',200,code)
    assert 'HttpOnly; Secure; SameSite=Strict' in r.getheader('Set-Cookie')
    cookie = r.getheader('Set-Cookie').split(';')[0]
    call('POST','/pair',401,code)
    call('GET','/api/state',200)
    call('POST','/api/configure',404,'{}')
    listing = json.loads(call('GET','/api/library',200)[1])
    path = '/file/'+listing[0]['id']
    r, data = call('HEAD',path,200)
    assert not data and int(r.getheader('Content-Length')) == len(content)
    assert call('GET',path,200)[1] == content
    for spec,expected in [('0-0',content[:1]),('2-50',content[2:51]),('500-',content[500:]),
            ('-5',content[-5:]),('1048572-9999999',content[-4:])]:
        r, data = call('GET',path,206,headers={'Range':'bytes='+spec})
        assert data == expected and r.getheader('Content-Range').endswith('/1048576')
    for spec in ['-0','-','7-2','1111111-','2-3,4-5','99999999999999999999999-']:
        call('GET',path,416,headers={'Range':'bytes='+spec})
    call('GET','/mini/'+listing[1]['id'],403)
    call('GET','/save/'+listing[1]['id'],200)
    for bad in ['../oops','bad\\file','.hidden','x\nx','']:
        call('POST','/upload',400,b'abc',{'X-Name':urllib.parse.quote(bad)})
    call('POST','/upload',201,content,{'X-Name':'hello%20world.mp3'})
    assert (folder/'hello world.mp3').read_bytes() == content
    subtitles=b'WEBVTT\n\n00:00.000 --> 00:01.000\nOne\n'
    call('POST','/upload',201,subtitles,{'X-Name':'test.vtt'})
    files={f['name']:'/file/'+f['id'] for f in json.loads(call('GET','/api/library',200)[1])}
    cap=files['test.vtt']
    call('GET',cap,401,headers={'Cookie':''})
    r, raw=call('GET',cap,200)
    assert raw==subtitles and r.getheader('Content-Type')=='text/vtt'

    # Pair a second browser and request distinct media ranges concurrently.
    server.stdin.write('r')
    server.stdin.flush()
    code2=json.dumps({'code':server.stdout.readline().strip()})
    second=call('POST','/pair',200,code2,{'Cookie':''})[0].getheader('Set-Cookie').split(';')[0]
    assert second and second != cookie
    with ThreadPoolExecutor(max_workers=2) as executor:
        movie=executor.submit(call,'GET',path,206,None,{'Range':'bytes=150001-720000'})
        music=executor.submit(call,'GET',files['hello world.mp3'],206,None,
                              {'Cookie':second,'Range':'bytes=128-524287'})
        assert movie.result()[1]==content[150001:720001]
        assert music.result()[1]==content[128:524288]
    call('POST','/logout',200,'{}')
    call('GET',cap,200,headers={'Cookie':second})
    call('POST','/logout',200,'{}',{'Cookie':second})
    call('GET',cap,401,headers={'Cookie':second})
    print('PASS  Player assets, protected captions, parallel movie/music byte ranges and independent sessions')
    call('GET',path,401)
    for _ in range(4):call('POST','/pair',401,'{}')
    call('POST','/pair',429,'{}')
    print('PASS  Pairing, cookie policy, allowed routes, byte ranges, upload, logout and rate limit')
finally:
    server.stdin.close()
    server.wait(timeout=5)
