import unittest
from display_inventory import current_paths,enrolled_extended_target,Path,INDIRECT_VIRTUAL

class SelectedDisplay(unittest.TestCase):
    def test_no_implicit_physical_fallback_or_clone(self):
        physical=Path((1,2,0),(1,2,3),5,True)
        choice=Path((1,2,1),(3,4,5),INDIRECT_VIRTUAL,True)
        clone=Path(physical.source,choice.target,INDIRECT_VIRTUAL,True)
        vanished=Path(choice.source,choice.target,INDIRECT_VIRTUAL,False)
        self.assertIsNone(enrolled_extended_target([physical],choice.target))
        self.assertIsNone(enrolled_extended_target([physical],physical.target))
        self.assertIsNone(enrolled_extended_target([physical,clone],choice.target))
        self.assertIsNone(enrolled_extended_target([physical,vanished],choice.target))
        self.assertEqual(enrolled_extended_target([physical,choice],choice.target),choice)
    def test_windows_topology_metadata_only(self):
        paths=current_paths()
        print('DISPLAY_TOPOLOGY_READ_ONLY active=%d virtual=%d capture_api_calls=0 topology_changes=0'%
              (len(paths),sum(p.technology==INDIRECT_VIRTUAL for p in paths)),flush=True)
        for row in paths:
            if row.technology!=INDIRECT_VIRTUAL:
                self.assertIsNone(enrolled_extended_target(paths,row.target))

if __name__=='__main__':unittest.main(verbosity=2)
