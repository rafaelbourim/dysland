import json,unittest
from display_inventory import Path,current_paths
from display_provider import FrameGeometry
from windows_monitor_module import BoundDisplaySource,status,gdi_source_name,target_device_path

class Provider:
    geometry=FrameGeometry()
    closed=0
    def frame_nv12(self,index):return bytes(self.geometry.width*self.geometry.height*3//2)
    def close(self):self.closed+=1

class MonitorModule(unittest.TestCase):
    def test_never_falls_back_to_physical_or_unapproved(self):
        calls=[]
        row=Path((1,2,3),(1,5,6),5,True)
        def factory(binding):calls.append(binding);raise AssertionError('must not acquire')
        for confirmed in (False,True):
            with self.assertRaises(PermissionError):
                BoundDisplaySource(row.target,FrameGeometry(),factory,user_confirmed=confirmed,paths=lambda:[row])
        self.assertEqual(calls,[])

    def test_virtual_change_during_fetch_is_dropped_and_released(self):
        row=Path((1,2,3),(1,5,6),17,True)
        other=Path((2,2,3),row.target,17,True)
        topology=[row];holder=Provider();calls=[]
        def fetch(index):
            topology[:]=[other]
            return Provider.frame_nv12(holder,index)
        holder.frame_nv12=fetch
        def factory(binding):calls.append(binding);return holder
        lease=BoundDisplaySource(row.target,holder.geometry,factory,user_confirmed=True,paths=lambda:topology,
                                source_name=lambda x:'enrolled',target_name=lambda x:'virtual-test-path',clock=lambda:0)
        with self.assertRaises(PermissionError):lease.frame_nv12(0)
        lease.close()
        self.assertEqual(holder.closed,1)
        self.assertEqual(calls[0].target,row.target)

    def test_same_ids_with_changed_device_path_are_rejected(self):
        row=Path((1,2,3),(1,5,6),17,True)
        identity=['enrolled-device']
        holder=Provider()
        lease=BoundDisplaySource(row.target,holder.geometry,lambda b:holder,user_confirmed=True,
                                 paths=lambda:[row],source_name=lambda x:'same-label',target_name=lambda x:identity[0])
        self.assertTrue(lease.still_valid())
        identity[0]='replacement-device-same-path-ids'
        with self.assertRaises(PermissionError):lease.frame_nv12(0)
        self.assertEqual(holder.closed,1)

    def test_same_ids_different_source_mode_drops_acquired_frame(self):
        target=(1,5,6); source=(1,2,3)
        base=(1280,720,4,100,0,1,1)
        for changed in ((1280,720,4,100,0,2,1),(1920,1080,4,100,0,1,1),None):
            mode=[base]
            holder=Provider();holder.closed=0
            def acquire(index):
                mode[0]=changed
                return Provider.frame_nv12(holder,index)
            holder.frame_nv12=acquire
            lease=BoundDisplaySource(target,holder.geometry,lambda b:holder,user_confirmed=True,
                paths=lambda:[Path(source,target,17,True,mode[0])],
                source_name=lambda t:'same-alias',target_name=lambda t:'same-device')
            self.assertTrue(lease.still_valid())
            with self.assertRaises(PermissionError):lease.frame_nv12(0)
            self.assertEqual(holder.closed,1)

    def test_expires_before_fetch_and_status_contains_no_hardware_identifiers(self):
        row=Path((1,2,3),(1,5,6),17,True)
        counter=[0.]
        holder=Provider()
        lease=BoundDisplaySource(row.target,holder.geometry,lambda b:holder,user_confirmed=True,
                                paths=lambda:[row], source_name=lambda x:'enrolled',target_name=lambda x:'virtual-test-path',clock=lambda:counter[0],duration=5)
        self.assertTrue(lease.still_valid())
        counter[0]=5.
        with self.assertRaises(PermissionError):lease.frame_nv12(0)
        self.assertEqual(holder.closed,1)
        info=status()
        self.assertFalse(info['extended_monitor_running'])
        self.assertFalse(info['remote_peer_bound'])
        self.assertFalse(info['pairing_available'])
        if info['active_indirect_virtual']==0:
            self.assertEqual(info['state'], 'capture_provider_not_attached' if info['active_amyuni_approved'] or info['active_indirect_virtual'] else 'no_virtual_display')
        paths=current_paths()
        self.assertTrue(all(target_device_path(r.target) for r in paths))
        aliases={r.source:gdi_source_name(r.source) for r in paths}
        self.assertTrue(all(name.startswith('\\\\.\\DISPLAY') for name in aliases.values()))
        print('WINDOWS_MODULE_STATUS '+json.dumps(info,sort_keys=True),flush=True)

if __name__=='__main__':unittest.main(verbosity=2)
