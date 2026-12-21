"""GPU-only same-TLS transition coordination, independent of Windows APIs."""
import time
PROFILES={0:((1920,1200),(1920,1200)),1:((1200,1920),(1200,1920))}
class SwitchGPU(Exception):
    def __init__(self,axis,count=0):
        super().__init__("gpu_orientation_requested")
        self.axis=axis
        self.count=count
class RecoverGpu(Exception):
    def __init__(self,count=0):
        super().__init__("gpu_acquisition_recovery")
        self.count=count
class TransitionDenied(PermissionError):pass

def recoverable_acquire(reason,count,send_in_progress,stages,exact_live):
    return bool(reason=="child_liveness_missing_hard" and count>0 and not send_in_progress
                and stages and tuple(stages[-1][:2])==("acquire",False) and exact_live())

def select_gpu_profile(axis, mode):
    if type(axis) is not int or axis not in PROFILES or tuple(mode[:2])!=PROFILES[axis][0]:
        raise TransitionDenied("exact_profile_required")
    return PROFILES[axis]

def run_gpu_epochs(*,initial,axis,run_epoch,rotate,refused,validate,allowed,notify,clock=time.monotonic):
    # run_epoch must unwound/close Job before SwitchGPU reaches this level.
    if not allowed() or not validate(axis,initial):
        raise TransitionDenied("initial_gpu_mode_unproven")
    target=initial
    deadline=None
    first_transition=None
    count=0
    recovered=False
    previous_pts=[None]
    def commit_pts(pts):
        if type(pts) is not int or (previous_pts[0] is not None and pts<=previous_pts[0]):
            raise TransitionDenied("cross_epoch_timestamp")
        previous_pts[0]=pts
    while allowed() and validate(axis,target):
        if deadline is not None and clock()>=deadline:raise TransitionDenied("gpu_switch_deadline")
        def first_frame_committed():
            nonlocal deadline, first_transition
            deadline=None
            first_transition=None
        try:
            return count+run_epoch(target,axis,deadline,commit_pts,first_frame_committed)
        except RecoverGpu as recover:
            if recovered or not allowed() or not validate(axis,target):
                raise TransitionDenied("gpu_recovery_refused")
            recovered=True
            count+=recover.count
            now=clock()
            if first_transition is None:first_transition=now
            deadline=first_transition+8
            if now>=deadline:raise TransitionDenied("gpu_recovery_deadline")
            notify("gpu_recovery","new_job_same_target")
        except SwitchGPU as switch:
            count+=switch.count
            if type(switch.axis) is not int or switch.axis not in PROFILES or switch.axis==axis:
                raise TransitionDenied("unexpected_switch")
            now=clock()
            if first_transition is None:first_transition=now
            deadline=first_transition+8
            if now>=deadline or not allowed() or not validate(axis,target):
                raise TransitionDenied("gpu_switch_scope_revoked")
            try:new=rotate(switch.axis)
            except refused:
                if not allowed() or not validate(axis,target):raise TransitionDenied("gpu_restore_unproven")
                notify("gpu_rotation_refused","last_gpu_axis_preserved")
                continue
            if new.target!=initial.target or not allowed() or not validate(switch.axis,new):
                raise TransitionDenied("gpu_new_target_unproven")
            axis,target=switch.axis,new
            notify("gpu_rotation_bound","portrait" if axis else "landscape")
    raise TransitionDenied("gpu_session_revoked")
