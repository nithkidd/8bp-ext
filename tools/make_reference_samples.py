"""Create temporary reference inputs; never includes the user's video in Git."""
import struct
import sys
from pathlib import Path
import cv2

out = Path('.local/reference')
out.mkdir(parents=True, exist_ok=True)
cap = cv2.VideoCapture(sys.argv[1])
for second in (0, 5, 15, 25, 35, 45):
    cap.set(cv2.CAP_PROP_POS_MSEC, second * 1000)
    ok, frame = cap.read()
    if not ok:
        raise RuntimeError(f'Cannot read frame at {second}s')
    height, width = frame.shape[:2]
    with (out / f'{second}.argb').open('wb') as stream:
        stream.write(struct.pack('>ii', width, height))
        for b, g, r in frame.reshape(-1, 3).tolist():
            stream.write(struct.pack('>I', 0xff000000 | r << 16 | g << 8 | b))
cap.release()
