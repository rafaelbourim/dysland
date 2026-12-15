import unittest
from monitor_pair_v2 import PairAttempt,response

class PairAuth(unittest.TestCase):
    def test_valid_once(self):
        p=PairAttempt(bytes(16))
        pin,secret=p.local_offer(); answer=response(secret,pin,p.challenge())
        self.assertTrue(p.verify(answer))
        self.assertFalse(p.verify(answer))
        with self.assertRaises(PermissionError):p.local_offer()
    def test_replay_different_nonce_and_bad_attempt(self):
        p=PairAttempt(bytes(16)); q=PairAttempt(bytes(16))
        pin,secret=p.local_offer()
        copied=response(secret,pin,q.challenge())
        correct=response(secret,pin,p.challenge())
        self.assertFalse(p.verify(copied))
        self.assertFalse(p.verify(correct))
    def test_wrong_pin_or_expired_or_canceled(self):
        for reason in ('pin','time','cancel'):
            clock=[0]
            p=PairAttempt(bytes(16),clock=lambda:clock[0],lifetime=3)
            pin,secret=p.local_offer()
            answer=response(secret,pin if reason!='pin' else b'q'*16,p.challenge())
            if reason=='time':clock[0]=3
            if reason=='cancel':p.cancel()
            self.assertFalse(p.verify(answer),reason)
