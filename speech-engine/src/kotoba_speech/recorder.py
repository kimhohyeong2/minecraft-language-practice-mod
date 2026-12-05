import io
import wave
from collections import deque
from threading import Lock

import sounddevice as sd


class Recorder:
    def __init__(self):
        self.stream = None
        self.buffer = deque(maxlen=1250)  # 25 seconds, 20 ms per block
        self.preroll = deque(maxlen=20)
        self.active = False
        self.lock = Lock()
        self.control = Lock()

    def callback(self, data, frames, timing, status):
        with self.lock:
            (self.buffer if self.active else self.preroll).append(bytes(data))

    def start(self):
        with self.control:
            if self.stream is None:
                stream = sd.RawInputStream(samplerate=16000, channels=1, dtype="int16",
                                           blocksize=320, callback=self.callback)
                try:
                    stream.start()
                except Exception:
                    stream.close()
                    raise
                self.stream = stream
            with self.lock:
                if self.active:
                    raise ValueError("Already recording")
                self.buffer.clear()
                self.buffer.extend(self.preroll)
                self.preroll.clear()
                self.active = True

    def stop(self):
        with self.lock:
            if not self.active:
                raise ValueError("No recording in progress")
            self.active = False
            pcm = b"".join(self.buffer)
            self.buffer.clear()
        out = io.BytesIO()
        with wave.open(out, "wb") as writer:
            writer.setparams((1, 2, 16000, 0, "NONE", ""))
            writer.writeframes(pcm)
        return out.getvalue(), len(pcm) // 32
