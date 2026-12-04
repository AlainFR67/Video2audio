import glob
import ipaddress
import os
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import threading
import time
import uuid
from urllib.parse import urlparse

from flask import Flask, jsonify, render_template, request, send_file


def find_ffmpeg() -> str:
    env_path = os.environ.get("V2A_FFMPEG")
    if env_path and os.path.isfile(env_path):
        return env_path
    path = shutil.which("ffmpeg")
    if path:
        return path
    try:
        import imageio_ffmpeg

        return imageio_ffmpeg.get_ffmpeg_exe()
    except (ImportError, FileNotFoundError):
        raise SystemExit(
            "FFmpeg introuvable. Installe-le avec le gestionnaire de paquets "
            "de ton système (ex. : apt install ffmpeg, pkg install ffmpeg) "
            "ou avec : pip install imageio-ffmpeg"
        )


FFMPEG = find_ffmpeg()

app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = 512 * 1024 * 1024  # 512 Mo

UPLOAD_DIR = tempfile.mkdtemp(prefix="video2audio_")

DOWNLOADS = {}
DOWNLOAD_TTL = 3600


def _purge_old_downloads():
    now = time.time()
    for job_id in list(DOWNLOADS):
        path, _, _, ts = DOWNLOADS[job_id]
        if now - ts > DOWNLOAD_TTL:
            _cleanup(path)
            DOWNLOADS.pop(job_id, None)

AUDIO_FORMATS = {
    "mp3": {"ext": "mp3", "mime": "audio/mpeg"},
    "wav": {"ext": "wav", "mime": "audio/wav"},
    "m4a": {"ext": "m4a", "mime": "audio/mp4"},
    "ogg": {"ext": "ogg", "mime": "audio/ogg"},
    "flac": {"ext": "flac", "mime": "audio/flac"},
}

DIRECT_MEDIA_RE = re.compile(
    r"\.(m3u8|mpd|mp4|webm|mkv|mov|avi|ts|flv|aac|mp3)$", re.IGNORECASE
)

SAFE_NAME = re.compile(r"[^\w\-. ]+", re.UNICODE)

DOWNLOAD_TIMEOUT = 900
CONVERT_TIMEOUT = 900


def safe_stem(name: str) -> str:
    stem = os.path.splitext(name)[0]
    stem = SAFE_NAME.sub("_", stem).strip("._ ") or "audio"
    return stem[:80]





def is_public_url(url: str) -> bool:
    parsed = urlparse(url)
    if parsed.scheme not in ("http", "https") or not parsed.hostname:
        return False
    try:
        infos = socket.getaddrinfo(parsed.hostname, None)
    except OSError:
        return False
    for info in infos:
        ip = ipaddress.ip_address(info[4][0])
        if not ip.is_global:
            return False
    return True


def last_stderr_line(result) -> str:
    stderr = result.stderr.decode("utf-8", "replace").strip().splitlines()
    return next((line for line in reversed(stderr) if line.strip()), "")


def _cleanup(*paths):
    for p in paths:
        for match in glob.glob(p) if any(c in p for c in "*?") else [p]:
            try:
                os.remove(match)
            except OSError:
                pass


def build_ffmpeg_cmd(src, fmt: str, out_path: str, input_opts=()) -> list:
    cmd = [FFMPEG, "-y", *input_opts, "-i", src, "-vn", "-map_metadata", "-1"]
    if fmt == "mp3":
        cmd += ["-codec:a", "libmp3lame", "-q:a", "2"]
    elif fmt == "wav":
        cmd += ["-codec:a", "pcm_s16le"]
    elif fmt == "m4a":
        cmd += ["-codec:a", "aac", "-b:a", "192k"]
    elif fmt == "ogg":
        cmd += ["-codec:a", "libvorbis", "-q:a", "5"]
    elif fmt == "flac":
        cmd += ["-codec:a", "flac"]
    cmd += [out_path]
    return cmd


def run_ffmpeg(cmd: list):
    try:
        result = subprocess.run(cmd, capture_output=True, timeout=CONVERT_TIMEOUT)
    except subprocess.TimeoutExpired:
        return None
    except OSError as e:
        return subprocess.CompletedProcess(cmd, -1, b"", f"Impossible de lancer FFmpeg : {e}".encode())
    return result


def stream_input_opts() -> list:
    return [
        "-reconnect", "1",
        "-reconnect_streamed", "1",
        "-reconnect_delay_max", "5",
        "-rw_timeout", "30000000",
    ]


def respond_audio(out_path: str, out_name: str, mime: str):
    job_id = uuid.uuid4().hex
    DOWNLOADS[job_id] = (out_path, out_name, mime, time.time())
    _purge_old_downloads()
    return jsonify(url=f"/download/{job_id}", filename=out_name)


def convert_from_file(video, fmt: str):
    conf = AUDIO_FORMATS[fmt]
    job_id = uuid.uuid4().hex
    src_path = os.path.join(UPLOAD_DIR, f"{job_id}_src")
    out_name = f"{safe_stem(video.filename)}.{conf['ext']}"
    out_path = os.path.join(UPLOAD_DIR, f"{job_id}_out.{conf['ext']}")

    video.save(src_path)
    try:
        result = run_ffmpeg(build_ffmpeg_cmd(src_path, fmt, out_path))
        if result is None:
            return jsonify(error="La conversion a dépassé le temps imparti (15 min)."), 504
        if result.returncode != 0 or not os.path.exists(out_path):
            detail = last_stderr_line(result)
            return jsonify(error=f"Échec de l'extraction audio. {_ffmpeg_failure_detail(result)}"), 422
    finally:
        _cleanup(src_path)
    return respond_audio(out_path, out_name, conf["mime"])


def convert_from_url(url: str, fmt: str):
    conf = AUDIO_FORMATS[fmt]
    job_id = uuid.uuid4().hex
    out_path = os.path.join(UPLOAD_DIR, f"{job_id}_out.{conf['ext']}")

    media_path = urlparse(url).path or ""
    if DIRECT_MEDIA_RE.search(media_path):
        stem = safe_stem(os.path.basename(media_path)) if media_path else "flux"
        out_name = f"{stem or 'flux'}.{conf['ext']}"
        try:
            result = run_ffmpeg(
                build_ffmpeg_cmd(url, fmt, out_path, input_opts=stream_input_opts())
            )
        finally:
            pass
        if result is None:
            return jsonify(error="La conversion a dépassé le temps imparti (15 min)."), 504
        if result.returncode != 0 or not os.path.exists(out_path):
            detail = last_stderr_line(result)
            return jsonify(
                error=f"Flux inaccessible ou illisible. {_ffmpeg_failure_detail(result)}"
            ), 422
        return respond_audio(out_path, out_name, conf["mime"])

    try:
        from yt_dlp import YoutubeDL
    except ImportError:
        return jsonify(
            error="yt-dlp est requis pour ce type de lien (pip install yt-dlp)."
        ), 400

    dl_tmpl = os.path.join(UPLOAD_DIR, f"{job_id}_%(title).60s.%(ext)s")
    ydl_opts = {
        "noplaylist": True,
        "quiet": True,
        "no_warnings": True,
        "noprogress": True,
        "format": "bestaudio/best",
        "outtmpl": dl_tmpl,
        "socket_timeout": 30,
    }
    try:
        with YoutubeDL(ydl_opts) as ydl:
            ydl.extract_info(url, download=True)
    except Exception as e:
        _cleanup(os.path.join(UPLOAD_DIR, f"{job_id}_*"))
        return jsonify(error=f"Téléchargement impossible : {_flat(str(e))[:400]}"), 422

    matches = [p for p in glob.glob(os.path.join(UPLOAD_DIR, f"{job_id}_*")) if "_out." not in p]
    if not matches:
        return jsonify(error="Téléchargement terminé mais aucun fichier audio trouvé."), 422
    src_path = matches[0]
    title_stem = safe_stem(os.path.splitext(os.path.basename(src_path))[0][len(job_id) + 1:])
    out_name = f"{title_stem or 'audio'}.{conf['ext']}"
    try:
        result = run_ffmpeg(build_ffmpeg_cmd(src_path, fmt, out_path))
        if result is None:
            return jsonify(error="La conversion a dépassé le temps imparti (15 min)."), 504
        if result.returncode != 0 or not os.path.exists(out_path):
            detail = last_stderr_line(result)
            return jsonify(error=f"Échec de l'extraction audio. {_ffmpeg_failure_detail(result)}"), 422
    finally:
        _cleanup(*matches)
    return respond_audio(out_path, out_name, conf["mime"])


@app.route("/download/<job_id>")
def download(job_id):
    entry = DOWNLOADS.pop(job_id, None)
    if not entry:
        return jsonify(error="Fichier introuvable ou déjà téléchargé."), 404
    path, name, mime, _ = entry
    response = send_file(path, mimetype=mime, as_attachment=True, download_name=name)
    threading.Timer(120, lambda: _cleanup(path)).start()
    return response


@app.route("/")
def index():
    return render_template(
        "index.html",
        formats=AUDIO_FORMATS.keys(),
        version=os.environ.get("V2A_APK_VERSION", "web"),
    )


@app.after_request
def no_cache(response):
    response.headers["Cache-Control"] = "no-store"
    return response


@app.route("/convert", methods=["POST"])
def convert():
    video = request.files.get("video")
    url = (request.form.get("url") or "").strip()
    fmt = request.form.get("format", "mp3").lower()

    if fmt not in AUDIO_FORMATS:
        return jsonify(error="Format audio non supporté."), 400

    if video and video.filename:
        return convert_from_file(video, fmt)

    if not url:
        return jsonify(error="Aucune vidéo ni URL reçue."), 400
    if not url.lower().startswith(("http://", "https://")):
        return jsonify(error="L'URL doit commencer par http:// ou https://."), 400
    if not is_public_url(url):
        return jsonify(error="URL inaccessible ou interdite (adresses locales/réservées bloquées)."), 400

    return convert_from_url(url, fmt)


def _flat(text: str) -> str:
    return " ".join(str(text).split())


def _ffmpeg_failure_detail(result) -> str:
    detail = _flat(last_stderr_line(result))
    if not detail:
        rc = result.returncode
        if rc is not None and rc < 0:
            detail = f"processus interrompu par le système (signal {-rc})"
        else:
            detail = f"aucun message d'erreur (code de retour {rc})"
    return f"[ffmpeg: {FFMPEG}] {detail}"


FFMPEG_OK = None


@app.route("/diag")
def diag():
    global FFMPEG_OK
    if FFMPEG_OK is None:
        try:
            r = subprocess.run([FFMPEG, "-version"], capture_output=True, timeout=20)
            FFMPEG_OK = r.returncode == 0
        except Exception:
            FFMPEG_OK = False
    return jsonify(
        version=os.environ.get("V2A_APK_VERSION", "web"),
        ffmpeg=FFMPEG,
        ffmpeg_ok=FFMPEG_OK,
    )


@app.errorhandler(Exception)
def handle_unexpected_error(e):
    from werkzeug.exceptions import HTTPException

    if isinstance(e, HTTPException):
        return e
    import traceback

    tb = traceback.format_exc().strip().splitlines()
    tail = " | ".join(tb[-3:])[:400]
    return jsonify(error=f"Erreur interne : {e} — {tail}"), 500


if __name__ == "__main__":
    app.run(host="127.0.0.1", port=8471, debug=False)
