import http.client
from pathlib import Path
from types import SimpleNamespace
import threading
import unittest
from unittest.mock import patch

from bridge import BridgeServer, Handler, ensure_reverse
from config import Pair, PORT

class Loopback(unittest.TestCase):
    def setUp(self):
        self.calls = []
        self.server = BridgeServer(("127.0.0.1", 0), Handler)
        self.server.pair = Pair(Path("test"), "TEST_ONLY", "0"*64)
        self.server.open_viewer = lambda: self.calls.append("start")
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()

    def tearDown(self):
        self.server.shutdown()
        self.thread.join()
        self.server.server_close()

    def request(self, path="/island-start", body=b"{}", method="POST", **extra):
        headers = {"Content-Type":"application/json",
                   "Authorization":"Bearer " + self.server.pair.token}
        headers.update(extra)
        from contextlib import closing
        with closing(http.client.HTTPConnection("127.0.0.1", self.server.server_port, timeout=3)) as conn:
            conn.request(method, path, body, headers)
            answer = conn.getresponse()
            answer.read()
            return answer.status

    def test_only_explicit_authorized_start(self):
        self.assertEqual(self.request(), 204)
        self.assertEqual(self.request(), 429)
        self.assertEqual(self.calls, ["start"])

    def test_no_web_origin_or_wrong_authorization(self):
        self.assertEqual(self.request(Origin="https://example.invalid"), 403)
        self.assertEqual(self.request(Authorization="Bearer invalid"), 403)
        self.assertEqual(self.request(Host="another.test"), 403)
        self.assertEqual(self.request(path="/other"), 404)
        self.assertEqual(self.request(body=b"[]"), 400)
        self.assertFalse(self.calls)

    def test_missing_device_fails_closed(self):
        self.server.open_viewer = lambda: self.fail_device()
        self.assertEqual(self.request(), 503)
        self.assertFalse(self.calls)

    def fail_device(self):
        raise RuntimeError("USB removed")

class Usb(unittest.TestCase):
    def setUp(self):
        self.pair = Pair(Path("test"), "TEST_ONLY", "0"*64)

    @patch("bridge.usb_serial", return_value=None)
    @patch("bridge.adb")
    def test_wrong_transport_never_rebinds(self, adb, serial):
        with self.assertRaises(RuntimeError):
            ensure_reverse(self.pair)
        adb.assert_not_called()

    @patch("bridge.usb_serial", return_value="TEST_ONLY")
    @patch("bridge.adb")
    def test_does_not_take_over_an_unrelated_mapping(self, adb, serial):
        adb.return_value = SimpleNamespace(returncode=0, stdout=f"UsbFfs tcp:{PORT} tcp:1234")
        self.assertFalse(ensure_reverse(self.pair))
        self.assertEqual(adb.call_count, 1)

    @patch("bridge.usb_serial", return_value="TEST_ONLY")
    @patch("bridge.adb")
    def test_maps_only_reserved_port(self, adb, serial):
        adb.return_value = SimpleNamespace(returncode=0, stdout="")
        self.assertTrue(ensure_reverse(self.pair))
        self.assertEqual(adb.call_args.args[1:],
                         ("-s", self.pair.serial, "reverse", "--no-rebind", f"tcp:{PORT}", f"tcp:{PORT}"))

if __name__ == "__main__":
    unittest.main()
