from dataclasses import replace
import unittest
from display_inventory import Path
from amyuni_provenance import select_amyuni, ADAPTER_GUID

class AmyuniProvenance(unittest.TestCase):
    def test_only_exact_adapter(self):
        good=Path((0,1,0),(0,1,256),5,True,(1024,768,4,2820,0,1,1))
        physical=Path((0,2,0),(0,2,256),5,True,(1920,1080,4,0,0,1,1))
        options=dict(adapter=lambda k: r"\\?\root#display#0000#"+ADAPTER_GUID if k[1]==1 else "pci",
                     check=lambda n:n=="0000",target_name=lambda t:r"\\?\display#default_monitor#foo")
        for rows in ([physical],[good,replace(good,target=(0,1,257))],
                     [good,replace(good,source=(0,1,1),target=(0,1,257))],
                     [replace(good,mode=None)],[replace(good,target=(0,2,257))]):
            with self.subTest(rows=rows): self.assertIsNone(select_amyuni(rows,**options))
        self.assertIsNone(select_amyuni([good],**(options|dict(check=lambda _:False))))
        self.assertIsNone(select_amyuni([good],**(options|dict(target_name=lambda _:"wrong"))))
        self.assertEqual(select_amyuni([physical,good],**options),good)

    def test_amyuni_provenance_revocation_drops_inflight_frame(self):
        from unittest.mock import patch
        from windows_monitor_module import BoundDisplaySource
        from display_provider import FrameGeometry
        good=Path((0,1,0),(0,1,256),5,True,(1024,768,4,2820,0,1,1))
        class InMemory:
            geometry=FrameGeometry(64,64)
            closed=False
            def frame_nv12(self,index):
                return bytes(64*64*3//2)
            def close(self):
                self.closed=True
        provider=InMemory()
        args=dict(user_confirmed=True,paths=lambda:[good], source_name=lambda _: "test",target_name=lambda _: "test")
        with self.assertRaises(PermissionError):
            BoundDisplaySource(good.target,provider.geometry,lambda _:provider,**args)
        with patch('amyuni_provenance.select_amyuni',side_effect=[good,good,None]):
            lease=BoundDisplaySource(good.target,provider.geometry,lambda _:provider,allow_amyuni=True,**args)
            with self.assertRaisesRegex(PermissionError,'during acquisition'):
                lease.frame_nv12(0)
            self.assertTrue(provider.closed)
