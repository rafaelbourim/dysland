import sys,struct,unittest
from dataclasses import replace
sys.path.insert(0,sys.argv[1])
from adaptive_orientation import OrientationSession,RotationRefused
from active_session import fit_capture
from display_inventory import Path
from fast_nv12 import LocalNv12
from mf_h264_encoder import encode_nv12
class Fake:
 def __init__(self, rows,fail=False):self.rows=rows;self.fail=fail;self.calls=[]
 def read(self,_):
  w,h,_,x,y,rotation,_=self.rows[0].mode
  data=bytearray(220)
  struct.pack_into('<iiI',data,76,x,y,rotation-1)
  struct.pack_into('<II',data,172,w,h)
  return bytes(data)
 def apply(self,name,blob,check_only=False):
  self.calls.append((name,check_only))
  if self.fail:raise OSError('unsupported')
  if not check_only:
   _,x,y,o=struct.unpack_from('<IiiI',blob,72); w,h=struct.unpack_from('<II',blob,172)
   current=self.rows[0];self.rows[0]=replace(current,mode=(w,h,4,x,y,o+1,1))
class Rotation(unittest.TestCase):
 def make(self,origin=2500,fail=False):
  fake_display=Path((1,1,0),(1,1,1),5,True,(1024,768,4,origin,0,1,1))
  physical=Path((0,0,0),(0,0,1),5,True,(1920,1080,4,0,0,1,1))
  rows=[fake_display,physical];api=Fake(rows,fail)
  s=OrientationSession(fake_display.target,paths=lambda:rows,choose=lambda v:v[0],gdi=lambda _:r'\\.\DISPLAY42',
                       name_of=lambda _:'exact-virtual',api=api,delay=lambda _:None)
  return s,rows,api
 def test_roundtrip(self):
  s,rows,api=self.make()
  self.assertEqual(s.rotate(1).mode[:2],(1200,1920))
  self.assertEqual(s.rotate(0).mode[:2],(1920,1200))
  self.assertTrue(s.restore())
  self.assertEqual(rows[0].mode[:2],(1024,768))
  self.assertEqual({n for n,_ in api.calls},{r'\\.\DISPLAY42'})
 def test_left_virtual_anchors_right_edge_both_rotations(self):
  session,rows,api=self.make(-1024)
  self.assertEqual(session.rotate(1).mode,(1200,1920,4,-1200,0,2,1))
  self.assertEqual(session.rotate(0).mode,(1920,1200,4,-1920,0,1,1))
  self.assertEqual(session.rotate(1).mode[:5],(1200,1920,4,-1200,0))
  self.assertTrue(session.restore())
  self.assertEqual(rows[0].mode[:5],(1024,768,4,-1024,0))
 def test_overlap_refused_unchanged(self):
  s,rows,api=self.make(1500)
  with self.assertRaises(RotationRefused):s.rotate(1)
  self.assertEqual(api.calls,[])
  self.assertTrue(s.stable())
 def test_os_refused_unchanged(self):
  s,rows,api=self.make(fail=True)
  with self.assertRaises(RotationRefused):s.rotate(1)
  self.assertTrue(s.stable())
 def test_non_target_move_blocks_restore(self):
  s,rows,api=self.make()
  s.rotate(1)
  rows[1]=replace(rows[1],mode=(1920,1080,4,-100,0,1,1))
  self.assertFalse(s.stable())
  self.assertFalse(s.restore())
 def test_encoder_and_converter_portrait(self):
  g=fit_capture((1200,1920))
  self.assertEqual((g.width,g.height),(720,1152))
  with LocalNv12(g) as convert:
   nv=convert.convert(bytes(g.width*g.height*4))
  self.assertEqual(len(nv),g.width*g.height*3//2)
  frame=encode_nv12([nv],g.width,g.height,force_frames=(0,))[0]
  self.assertTrue(frame.startswith(b'\0\0'))
unittest.main(argv=[sys.argv[0]],verbosity=2)
