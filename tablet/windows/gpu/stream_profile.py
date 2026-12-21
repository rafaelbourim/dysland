MAX_SHORT=900
MAX_LONG=1440
USB_FPS=30
BITRATE=8500000

def valid_dimensions(w,h):
    return (w,h) in ((1920,1200),(1200,1920)) or (64<=min(w,h)<=MAX_SHORT and max(w,h)<=MAX_LONG and w%2==h%2==0)
