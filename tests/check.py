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
    for asset in ('/gallery.js','/players.js','/players.css','/server.js','/server.css'):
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
    poster='/art/'+listing[0]['id']
    call('GET',poster,401,headers={'Cookie':''})
    assert call('GET',poster,200)[1]==b'preview-test.mp4'
    call('GET','/photo/'+listing[0]['id'],404)
    call('GET','/art/'+listing[1]['id'],404)
    call('POST','/api/playMovie',404,'{}')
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
    def command(char):
        server.stdin.write(char)
        server.stdin.flush()
        return server.stdout.readline().strip()

    def pair(char):
        body=json.dumps({'code':command(char)})
        result=call('POST','/pair',200,body,{'Cookie':''})[0].getheader('Set-Cookie')
        assert "Max-Age=2592000" in result
        return {'Cookie':result.split(';')[0]}

    guest={'Cookie':second}
    state=json.loads(call('GET','/api/state',200,headers=guest)[1])
    assert state['role']=='viewer' and not state['uploads'] and not state['devices'] and 'note' not in state
    for op in ['device','note','ask']:
        call('POST','/api/'+op,403,'{}',guest)
    call('POST','/upload',403,b'abc',{**guest,'X-Name':'nope.jpg'})
    for reserved in ['HomeOS-part-collision','HomeOS-trash-x','homeos-user-test']:
        call('POST','/upload',400,b'abc',{'X-Name':reserved})
    family=pair('f')
    call('POST','/api/note',200,'{"text":"household"}',family)
    assert json.loads(call('GET','/api/state',200,headers=family)[1])['note']=='household'
    personal=pair('p')
    assert json.loads(call('GET','/api/library',200,headers=personal)[1])==[]
    call('POST','/upload',201,b'abc',{**personal,'X-Name':'own.html'})
    personal_list=json.loads(call('GET','/api/library',200,headers=personal)[1])
    assert len(personal_list)==1 and personal_list[0]['dir']==''
    private_id=personal_list[0]['id']
    assert call('GET','/save/'+private_id,200,headers=personal)[1]==b'abc'
    call('GET',path,404,headers=personal)
    for shared in [family,guest,{'Cookie':cookie}]:
        assert private_id.encode() not in call('GET','/api/library',200,headers=shared)[1]
        for prefix in ('/save/','/mini/','/file/'):
            call('GET',prefix+private_id,404,headers=shared)
    anon={'Cookie':''}
    link='/s/'+command('d')
    assert call('GET',link,200,headers=anon)[1]==content
    assert 'attachment' in call('HEAD',link,200,headers=anon)[0].getheader('Content-Disposition')
    assert command('x')=='ok'
    call('GET',link,404,headers=anon)
    call('POST','/upload',201,b'preview',{**personal,'X-Name':'photo.jpg'})
    photo_id=next(x['id'] for x in json.loads(call('GET','/api/library',200,headers=personal)[1]) if x['name']=='photo.jpg')
    for prefix in ['/art/','/photo/']:
        call('GET',prefix+photo_id,200,headers=personal)
        call('GET',prefix+photo_id,404,headers=family)
        call('GET',prefix+photo_id,404,headers=guest)
    assert command('t')=='ok'
    assert any(f.read_bytes()==b'photo' for f in folder.glob('HomeOS-user-*/image.jpeg'))
    assert b'image.jpeg' not in call('GET','/api/library',200,headers=family)[1]
    code3=json.dumps({'code':command('b')})
    call('POST','/pair',401,code3)
    token=json.loads(call('POST','/backup/pair',200,code3,anon)[1])['token']
    call('GET','/api/state',401,headers={'Cookie':'__Host-homeos='+token})
    call('POST','/backup',400,b'abc',{'Authorization':'Bearer '+token,'X-Name':'text.txt'})
    call('POST','/backup',401,b'abc',{'X-Name':'image.png'})
    print('PASS  Profile isolation, download-only QR links, VPN policy, trusted access and pinned photo backup')
    if os.environ.get("TEST_CLIPS")=="1":
        # Silent synthetic test patterns only. Check the delivered bytes with a desktop decoder.
        for ext,encoder,extra in [('mp4','libx264',['-movflags','+faststart']),
            ('mkv','libx265',['-x265-params','log-level=error:pools=none:frame-threads=1']),
            ('webm','libvpx-vp9',['-deadline','realtime'])]:
            name='clip.'+ext
            source=scratch/name
            subprocess.run(['ffmpeg','-v','error','-f','lavfi','-i','testsrc2=size=320x180:rate=12',
                '-t','2','-an','-c:v',encoder,'-threads','1',*extra,str(source)],check=True)
            call('POST','/upload',201,source.read_bytes(),{'X-Name':name})
            clip=next(x for x in json.loads(call('GET','/api/library',200)[1]) if x['name']==name)
            assert clip['kind']=='movies'
            medium='/file/'+clip['id']
            start=call('GET',medium,206,headers={'Range':'bytes=0-4095'})[1]
            rest=call('GET',medium,206,headers={'Range':'bytes=4096-'})[1]
            assert start+rest==source.read_bytes()
            subprocess.run(['ffmpeg','-v','error','-xerror','-i','pipe:0','-f','null','-'],
                input=start+rest,check=True)
        print('PASS  H.264 MP4, HEVC MKV and VP9 WebM uploads, ranged reads and desktop decoding')
    call('POST','/logout',200,'{}')
    call('GET',cap,200,headers={'Cookie':second})
    call('POST','/logout',200,'{}',{'Cookie':second})
    call('GET',cap,401,headers={'Cookie':second})
    print('PASS  Player assets, protected captions, parallel movie/music byte ranges and independent sessions')
    call('GET',path,401)
    for _ in range(3):call('POST','/pair',401,'{}')
    call('POST','/pair',429,'{}')
    print('PASS  Pairing, cookie policy, allowed routes, byte ranges, upload, logout and rate limit')
finally:
    server.stdin.close()
    server.wait(timeout=5)
