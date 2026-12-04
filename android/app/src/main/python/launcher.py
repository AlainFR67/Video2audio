"""Point d'entrée Android (Chaquopy) : extrait FFmpeg puis démarre le serveur Flask."""

import os
import threading
import time


def _resolve_ffmpeg(context) -> str:
    try:
        candidate = os.path.join(str(context.getApplicationInfo().nativeLibraryDir), "libffmpegexec.so")
        if os.path.exists(candidate):
            return candidate
    except Exception:
        pass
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
    try:
        _main(context)
    except BaseException:
        import traceback

        tb = traceback.format_exc()
        try:
            with open(os.path.join(str(context.getFilesDir()), "startup_error.txt"), "w") as f:
                f.write(tb)
        except OSError:
            pass
        raise


def _main(context):
    files_dir = str(context.getFilesDir())
    ffmpeg = _resolve_ffmpeg(context)
    with open(os.path.join(files_dir, "startup_log.txt"), "w") as f:
        f.write("ffmpeg: " + ffmpeg + "\n")

    lib_dir = os.path.dirname(ffmpeg)
    existing = os.environ.get("LD_LIBRARY_PATH", "")
    if lib_dir not in existing.split(":"):
        os.environ["LD_LIBRARY_PATH"] = lib_dir + ((":" + existing) if existing else "")

    os.environ["V2A_FFMPEG"] = ffmpeg
    os.environ["V2A_APK_VERSION"] = "1.2.0-apk"
    cache = str(context.getCacheDir())
    os.environ.setdefault("TMPDIR", cache)
    os.chdir(cache)

    import app as app_module

    with open(os.path.join(files_dir, "startup_log.txt"), "a") as f:
        f.write("ffmpeg utilisé: " + app_module.FFMPEG + "\n")

    threading.Thread(
        target=app_module.app.run,
        kwargs={"host": "127.0.0.1", "port": 8471, "threaded": True, "use_reloader": False},
        daemon=True,
    ).start()

    import socket

    for _ in range(100):
        try:
            with socket.create_connection(("127.0.0.1", 8471), timeout=1):
                with open(os.path.join(files_dir, "startup_log.txt"), "a") as f:
                    f.write("serveur: OK\n")
                return
        except OSError:
            time.sleep(0.2)
    with open(os.path.join(files_dir, "startup_log.txt"), "a") as f:
        f.write("serveur: JAMAIS DÉMARRÉ\n")
