"""Point d'entrée Android (Chaquopy) : extrait FFmpeg puis démarre le serveur Flask."""

import os
import threading
import time


def _extract_ffmpeg(context) -> str:
    dest = os.path.join(str(context.getFilesDir()), "ffmpeg")
    if not os.path.exists(dest):
        from java import jbyte, jarray

        assets = context.getAssets()
        stream = assets.open("ffmpeg")
        out = open(dest, "wb")
        buf = jarray(jbyte)(65536)
        try:
            while True:
                n = stream.read(buf)
                if n < 0:
                    break
                out.write(bytes(buf[:n]))
        finally:
            out.close()
            stream.close()
    os.chmod(dest, 0o755)
    return dest


def main(context):
    os.environ["V2A_FFMPEG"] = _extract_ffmpeg(context)
    cache = str(context.getCacheDir())
    os.environ.setdefault("TMPDIR", cache)
    os.chdir(cache)

    import app as app_module

    threading.Thread(
        target=app_module.app.run,
        kwargs={"host": "127.0.0.1", "port": 5000, "threaded": True, "use_reloader": False},
        daemon=True,
    ).start()

    import socket

    for _ in range(100):
        try:
            with socket.create_connection(("127.0.0.1", 5000), timeout=1):
                return
        except OSError:
            time.sleep(0.2)
