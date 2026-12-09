// Scan the patient's QR with the camera or from a photo, then submit the link through the paste form.
(function () {
  'use strict';
  var PREFIX = 'shlink:/';
  var form = document.getElementById('receive-form');
  var link = document.getElementById('link');
  var scanBtn = document.getElementById('scan-start');
  var stopBtn = document.getElementById('scan-stop');
  var photo = document.getElementById('qr-photo');
  var video = document.getElementById('scan-video');
  var box = document.getElementById('scan-box');
  var status = document.getElementById('scan-status');
  if (!form || !link || !scanBtn || !video) { return; }

  scanBtn.hidden = false; // without JavaScript the button stays hidden and the form still works
  var stream = null;
  var timer = null;
  var detector = null;
  var canvas = document.createElement('canvas');
  var ctx = canvas.getContext('2d', { willReadFrequently: true });

  function say(text, bad) {
    status.textContent = text;
    status.className = bad ? 'bad' : '';
  }

  function nativeDetector() {
    if (detector === null) {
      try {
        detector = 'BarcodeDetector' in window ? new window.BarcodeDetector({ formats: ['qr_code'] }) : false;
      } catch (e) {
        detector = false;
      }
    }
    return detector;
  }

  /** Decodes a frame or image: the native detector when there is one, the vendored jsQR otherwise. */
  function decode(source, width, height) {
    var native = nativeDetector();
    var viaJs = function () {
      canvas.width = width;
      canvas.height = height;
      ctx.drawImage(source, 0, 0, width, height);
      var code = window.jsQR && window.jsQR(ctx.getImageData(0, 0, width, height).data, width, height);
      return code ? code.data : null;
    };
    if (!native) { return Promise.resolve(viaJs()); }
    return native.detect(source).then(function (found) {
      return found.length ? found[0].rawValue : viaJs();
    }, function () { return viaJs(); });
  }

  function submit(text) {
    link.value = text;
    photo.value = '';
    say('Reading…');
    form.requestSubmit();
  }

  function stop() {
    if (timer) { clearTimeout(timer); timer = null; }
    if (stream) { stream.getTracks().forEach(function (t) { t.stop(); }); stream = null; }
    video.srcObject = null;
    box.hidden = true;
    scanBtn.hidden = false;
  }

  function tick() {
    if (!stream) { return; }
    if (video.readyState < 2 || !video.videoWidth) { timer = setTimeout(tick, 150); return; }
    decode(video, video.videoWidth, video.videoHeight).then(function (text) {
      if (!stream) { return; }
      if (text && text.indexOf(PREFIX) === 0) {
        stop();
        submit(text.trim());
      } else {
        if (text) { say('That QR is not a lab order (it does not start with ' + PREFIX + '). Keep scanning.', true); }
        timer = setTimeout(tick, 200);
      }
    });
  }

  function denied(e) {
    var blocked = e && (e.name === 'NotAllowedError' || e.name === 'SecurityError');
    say((blocked ? 'Camera access was not allowed.' : 'The camera could not be started.')
        + ' Paste the link or choose a photo of the QR instead.', true);
  }

  function start() {
    if (!navigator.mediaDevices || !navigator.mediaDevices.getUserMedia || !window.isSecureContext) {
      say('The camera needs a secure page (HTTPS or localhost). Paste the link or choose a photo of the QR instead.', true);
      return;
    }
    say('Starting the camera…');
    navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: 'environment' } }, audio: false })
      .then(function (s) {
        stream = s;
        video.srcObject = s;
        box.hidden = false;
        scanBtn.hidden = true;
        return video.play();
      })
      .then(function () {
        say('Point the camera at the QR');
        stopBtn.focus();
        tick();
      })
      .catch(function (e) { stop(); denied(e); });
  }

  function fromPhoto() {
    var file = photo.files && photo.files[0];
    if (!file) { return; }
    say('Reading…');
    var done = function (text, bitmap) {
      if (bitmap && bitmap.close) { bitmap.close(); }
      if (text && text.indexOf(PREFIX) === 0) { submit(text.trim()); }
      else if (text) { say('That QR is not a lab order (it does not start with ' + PREFIX + '). Choose another photo.', true); photo.value = ''; }
      else { form.requestSubmit(); } // let the server try to read it before giving up
    };
    var load = window.createImageBitmap ? createImageBitmap(file) : new Promise(function (ok, no) {
      var img = new Image();
      img.onload = function () { ok(img); };
      img.onerror = no;
      img.src = URL.createObjectURL(file);
    });
    load.then(function (bmp) {
      var w = bmp.width, h = bmp.height;
      var scale = Math.min(1, 1600 / Math.max(w, h));
      return decode(bmp, Math.round(w * scale), Math.round(h * scale)).then(function (t) { done(t, bmp); });
    }).catch(function () { form.requestSubmit(); });
  }

  scanBtn.addEventListener('click', start);
  stopBtn.addEventListener('click', function () { stop(); say('Camera stopped.'); scanBtn.focus(); });
  photo.addEventListener('change', fromPhoto);
  window.addEventListener('pagehide', stop);
  document.addEventListener('visibilitychange', function () { if (document.hidden) { stop(); } });
})();
