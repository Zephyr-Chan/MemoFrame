"""HTTP integration test using two real test accounts and an isolated database."""
import base64
import json
import tempfile
import threading
import unittest
from pathlib import Path
from urllib.request import urlopen, Request
from urllib.error import HTTPError
from community import Service

class CommunityTest(unittest.TestCase):
    def test_complete_flow_and_visibility(self):
        with tempfile.TemporaryDirectory() as temp:
            service=Service(('127.0.0.1',0),str(Path(temp)/'test.sqlite3'))
            thread=threading.Thread(target=service.serve_forever,daemon=True); thread.start()
            self.url=f'http://127.0.0.1:{service.server_port}/v1'
            try:
                a=self.call('POST','/register',{'login':'alice','password':'test-secret-one','name':'Alice'})
                b=self.call('POST','/register',{'login':'bob','password':'test-secret-two','name':'Bob'})
                t=a['token']; u=b['token']
                self.assertEqual(a['id'],self.call('POST','/login',{'login':'alice','password':'test-secret-one'})['id'])
                self.assertEqual(401,self.call('POST','/login',{'login':'alice','password':'wrong-password'},expected=401))
                photo=Path(__file__).resolve().parents[1]/'app/src/main/assets/demo/coast.jpg'
                payload={'body':'A memory','visibility':'FRIENDS','key':'test-1','photos':[base64.b64encode(photo.read_bytes()).decode()]}
                pid=self.call('POST','/posts',payload,t)['id']
                self.assertEqual(pid,self.call('POST','/posts',payload,t)['id'])
                self.assertEqual([],self.call('GET','/posts?scope=all',token=u)['items'])
                self.call('GET',f'/posts/{pid}/photo/0',token=u,expected=404)
                self.call('POST','/friends',{'id':a['id'],'action':'request'},u)
                self.assertEqual('FRIEND_REQUEST',self.call('GET','/notifications',token=t)['items'][0]['kind'])
                self.call('POST','/friends',{'id':b['id'],'action':'accept'},t)
                self.assertEqual(pid,self.call('GET','/posts?scope=friend',token=u)['items'][0]['id'])
                self.assertEqual(photo.read_bytes(),self.call('GET',f'/posts/{pid}/photo/0',token=u,binary=True))
                self.call('POST',f'/posts/{pid}/like',{'liked':True},u);self.call('POST',f'/posts/{pid}/like',{'liked':True},u)
                self.call('POST',f'/posts/{pid}/comments',{'body':'Nice photo'},u)
                post=self.call('GET','/posts?scope=mine',token=t)['items'][0]
                self.assertEqual(1,post['likes']);self.assertEqual(1,post['comments'])
                notices=self.call('GET','/notifications',token=t)['items'];self.assertEqual(1,sum(n['kind']=='LIKE' for n in notices))
                self.assertIn('COMMENT',[n['kind'] for n in notices]);self.call('POST','/notifications',{},t)
                self.assertTrue(all(n['read']==1 for n in self.call('GET','/notifications',token=t)['items']))
                self.call('DELETE',f'/posts/{pid}',token=u,expected=403)
                album=self.call('POST','/albums',{'title':'共同记忆'},t)['id']
                path=f'/albums/{album}'
                def alerts(token):
                    return [n['kind'] for n in self.call('GET','/notifications',token=token)['items']
                            if n.get('album_id') == album]
                self.call('GET',path,token=u,expected=404)
                self.call('POST',path+'/members',{'id':b['id'],'role':'VIEWER'},t)
                self.call('GET',path,token=u,expected=403)
                self.assertEqual(['ALBUM_INVITE'],alerts(u))
                self.call('POST',path+'/accept',{},u)
                self.assertEqual([],alerts(u))
                self.call('POST',path+'/photos',payload,u,expected=403)
                self.call('POST',path+'/photos',payload,t)
                image=path+'/photos/'+str(self.call('GET',path,token=u)['photos'][0]['id'])
                self.assertEqual(photo.read_bytes(),self.call('GET',image,token=u,binary=True))
                self.call('POST',path+'/members',{'id':b['id'],'role':'EDITOR'},t)
                self.call('POST',path+'/photos',payload,u)
                self.assertEqual(['ALBUM_PHOTOS'],alerts(t))
                self.assertEqual(['ALBUM_PHOTOS'],alerts(u))
                self.assertEqual(2,len(self.call('GET',path,token=t)['photos']))
                self.call('DELETE',image,token=u,expected=403)
                self.call('POST',path+'/members',{'id':b['id'],'role':'REMOVE'},t)
                self.call('GET',image,token=u,expected=404)
                self.assertEqual([],alerts(u))
                self.assertEqual([],alerts(t))
                self.call('POST','/friends',{'id':a['id'],'action':'remove'},u)
                self.call('GET',f'/posts/{pid}/photo/0',token=u,expected=404)
                self.call('POST','/friends',{'id':a['id'],'action':'block'},u)
                self.call('POST','/friends',{'id':b['id'],'action':'request'},t,expected=403)
                self.call('POST','/friends',{'id':a['id'],'action':'unblock'},u)
                self.call('POST','/logout',{},u);self.call('GET','/me',token=u,expected=401)
            finally:
                service.shutdown();service.server_close();thread.join()
    def test_email_code_reset_refresh_and_delete(self):
        sent=[]
        with tempfile.TemporaryDirectory() as temp:
            service=Service(('127.0.0.1',0),str(Path(temp)/'email.sqlite3'),mailer=lambda email,code,purpose:sent.append((email,code,purpose)),otp_secret='fixture-only')
            thread=threading.Thread(target=service.serve_forever,daemon=True);thread.start()
            self.url=f'http://127.0.0.1:{service.server_port}/v1'
            email='alice@example.test'; password='test-password-one'
            try:
                self.assertTrue(self.call('GET','/auth/capabilities')['email_codes'])
                self.call('POST','/auth/email-code',{'login':email,'purpose':'register'})
                code=sent[-1][1];self.call('POST','/auth/email-code',{'login':email,'purpose':'register'},expected=429)
                invalid='000000' if code!='000000' else '111111'
                self.call('POST','/register',{'login':email,'password':password,'name':'Alice','code':invalid},expected=400)
                result=self.call('POST','/register',{'login':email,'password':password,'name':'Alice','code':code});old=result['token']
                self.call('POST','/auth/email-code',{'login':email,'purpose':'login'})
                new=self.call('POST','/auth/email-login',{'login':email,'code':sent[-1][1]})['token']
                refreshed=self.call('POST','/session/refresh',{},new)['token'];self.call('GET','/me',token=new,expected=401)
                self.call('POST','/auth/email-code',{'login':email,'purpose':'reset'})
                self.call('POST','/auth/reset-password',{'login':email,'code':sent[-1][1],'password':'test-password-two'})
                self.call('GET','/me',token=old,expected=401);self.call('GET','/me',token=refreshed,expected=401)
                logged=self.call('POST','/login',{'login':email,'password':'test-password-two'})['token']
                self.call('POST','/posts',{'body':'fixture','visibility':'PRIVATE','key':'key-2'},logged)
                self.call('POST','/me/delete',{'password':'test-password-two'},logged)
                self.call('GET','/me',token=logged,expected=401)
                self.call('POST','/login',{'login':email,'password':'test-password-two'},expected=401)
            finally:
                service.shutdown();service.server_close();thread.join()

    def call(self,method,path,body=None,token=None,expected=200,binary=False):
        headers={'Content-Type':'application/json'}
        if token: headers['Authorization']='Bearer '+token
        request=Request(self.url+path,data=None if body is None else json.dumps(body).encode(),headers=headers,method=method)
        try:
            with urlopen(request,timeout=10) as response:
                self.assertEqual(expected,response.status);raw=response.read();return raw if binary else json.loads(raw)
        except HTTPError as error:
            with error: self.assertEqual(expected,error.code);return error.code

if __name__=='__main__':unittest.main()
