"""Read-only instrumentation overlay; importing does not open capture."""
import contextlib,sys,time
from pathlib import Path
def trace(stage,event,started=0):
    elapsed=(time.perf_counter_ns()-started)/1e6 if started else 0
    print(f'WGC_STAGE {stage} {event} qpc_ns={time.perf_counter_ns()} elapsed_ms={elapsed:.3f}',file=sys.stderr,flush=True)
@contextlib.contextmanager
def span(stage):
    started=time.perf_counter_ns();trace(stage,'begin')
    try:yield
    except BaseException:trace(stage,'failed',started);raise
    else:trace(stage,'done',started)
def patch(source,pairs):
    for a,b in pairs:
        if source.count(a)!=1:raise ValueError(f'Startup overlay anchor changed: {a}')
        source=source.replace(a,b,1)
    return source
PAIRS=(
('    meta=resolve_exact(binding,check)','    with span("exact_hmonitor"):\n        meta=resolve_exact(binding,check)'),
('        device=scope.enter_context(nvidia_device())','        with span("d3d_nvidia_device"):\n            device=scope.enter_context(nvidia_device())'),
('        info,pool,session=scope.enter_context(setup_only(scope,metadata=meta,device=device,authorize=allow,private_handles=True))','        with span("winrt_pool_and_session"):\n            info,pool,session=scope.enter_context(setup_only(scope,metadata=meta,device=device,authorize=allow,private_handles=True))'),
('        require_cursor_and_border(session)','        with span("cursor_and_indicator"):\n            require_cursor_and_border(session)'),
('        convert=vp_converter(scope,device,ctx,borrow.owned,width,height,out_w,out_h)','        with span("d3d_owned_video_processor"):\n            convert=vp_converter(scope,device,ctx,borrow.owned,width,height,out_w,out_h)'),
('            push,_=enc.enter_context(bench_factory()(out_w,out_h,30,12000000,device))','            with span("mf_nvidia_encoder_activation"):\n                push,_=enc.enter_context(bench_factory()(out_w,out_h,30,12000000,device))'),
('                self.abi.start()','                with span("winrt_start_capture"):\n                    self.abi.start()'),
('                self.last=stamp','                if self.last is None:trace("first_owned_frame","done",self.first_attempt_ns)\n                self.last=stamp'),
('        self.last_dequeue=None','        self.last_dequeue=None\n        self.first_attempt_ns=0'),
('        self.timings={}\n        self.guard()','        self.timings={}\n        if not self.first_attempt_ns:\n            self.first_attempt_ns=time.perf_counter_ns()\n            trace("first_owned_frame","begin")\n        self.guard()')
)
def load_backend(module):
    src=Path(module.__file__).read_text(encoding='utf-8-sig')
    env=dict(module.__dict__,span=span,trace=trace)
    exec(compile(patch(src,PAIRS),'<startup timing isolated overlay>','exec'),env)
    return env['_backend']
if __name__=='__main__':
    import unittest,io
    class T(unittest.TestCase):
        def test_failure_keeps_error_and_end_tag(self):
            log=io.StringIO()
            with contextlib.redirect_stderr(log):
                with self.assertRaises(OSError):
                    with span('mock_native'):raise OSError('dummy')
            self.assertIn('mock_native begin',log.getvalue())
            self.assertIn('mock_native failed',log.getvalue())
        def test_anchors_and_syntax(self):
            source=Path(sys.argv[1]).read_text(encoding='utf-8-sig')
            compile(patch(source,PAIRS),'<overlay>','exec')
            with self.assertRaises(ValueError):patch(source.replace(PAIRS[0][0],'not-the-anchor'),PAIRS)
    unittest.main(argv=[sys.argv[0]])
