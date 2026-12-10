<?php

declare(strict_types=1);

require __DIR__ . '/lib/DarijaClient.php';

$config = require __DIR__ . '/config.php';
$client = new DarijaClient(
    (string) $config['base_url'],
    (string) $config['username'],
    (string) $config['password'],
    (int) $config['timeout']
);

function e(?string $value): string
{
    return htmlspecialchars((string) $value, ENT_QUOTES | ENT_SUBSTITUTE, 'UTF-8');
}

$sourceText = '';
$sourceLanguage = 'auto';
$result = null;
$error = null;
$health = null;
$healthError = null;

if ($_SERVER['REQUEST_METHOD'] === 'POST') {
    $sourceText = trim((string) ($_POST['text'] ?? ''));
    $sourceLanguage = (string) ($_POST['sourceLanguage'] ?? 'auto');

    if ($sourceText === '') {
        $error = 'Please enter some text to translate.';
    } else {
        try {
            $result = $client->translate($sourceText, $sourceLanguage);
        } catch (DarijaApiException $exception) {
            $error = $exception->getMessage();
        }
    }
}

try {
    $health = $client->health();
} catch (DarijaApiException $exception) {
    $healthError = $exception->getMessage();
}

$provider = $health['translation']['provider'] ?? 'unknown';
$model = $health['translation']['model'] ?? 'unknown';
$online = $health !== null;
?>
<!doctype html>
<html lang="en">
<head>
  <meta charset="utf-8">
  <meta name="viewport" content="width=device-width, initial-scale=1">
  <title>Darija Translator · PHP client</title>
  <style>
    :root {
      --bg: #0e1220;
      --panel: #161b2e;
      --text: #eef1ff;
      --muted: #9aa4c7;
      --accent: #7c6cff;
      --accent-2: #22c3a6;
      --danger: #ff6b7a;
      --warning: #ffcf7a;
      --border: rgba(255,255,255,.1);
      --shadow: 0 24px 80px rgba(0,0,0,.45);
    }
    * { box-sizing: border-box; }
    body {
      margin: 0; min-height: 100vh; padding: 34px 18px 50px; color: var(--text);
      font-family: "Segoe UI", system-ui, -apple-system, sans-serif;
      background:
        radial-gradient(850px 480px at 8% -12%, rgba(124,108,255,.3), transparent 65%),
        radial-gradient(700px 420px at 108% 4%, rgba(34,195,166,.16), transparent 60%),
        var(--bg);
    }
    .wrap { max-width: 1080px; margin: 0 auto; }
    header { display: flex; align-items: center; justify-content: space-between; gap: 16px; margin-bottom: 26px; flex-wrap: wrap; }
    .brand { display: flex; align-items: center; gap: 14px; }
    .logo {
      width: 48px; height: 48px; border-radius: 15px; display: grid; place-items: center;
      font-size: 27px; font-weight: 700; background: linear-gradient(135deg, var(--accent), #4a3fd1);
      box-shadow: 0 12px 32px rgba(124,108,255,.35);
    }
    h1 { font-size: 24px; margin: 0; letter-spacing: -.02em; }
    .sub { margin: 3px 0 0; color: var(--muted); font-size: 13px; }
    .pill {
      display: inline-flex; align-items: center; gap: 8px; font-size: 12px; color: var(--accent-2);
      border: 1px solid rgba(34,195,166,.35); background: rgba(34,195,166,.08);
      padding: 8px 13px; border-radius: 999px; white-space: nowrap;
    }
    .pill.offline { color: var(--danger); border-color: rgba(255,107,122,.35); background: rgba(255,107,122,.08); }
    .dot { width: 8px; height: 8px; border-radius: 50%; background: currentColor; }
    .grid { display: grid; grid-template-columns: 1.3fr .9fr; gap: 20px; align-items: start; }
    @media (max-width: 880px) { .grid { grid-template-columns: 1fr; } }
    .card {
      background: linear-gradient(180deg, rgba(255,255,255,.04), rgba(255,255,255,.015)), var(--panel);
      border: 1px solid var(--border); border-radius: 20px; padding: 24px; box-shadow: var(--shadow);
    }
    h2 { font-size: 12px; text-transform: uppercase; letter-spacing: .13em; color: var(--muted); margin: 0 0 16px; }
    label { display: block; font-size: 12px; color: var(--muted); margin: 0 0 6px; }
    textarea, select {
      width: 100%; border: 1px solid var(--border); border-radius: 12px; background: rgba(0,0,0,.22);
      color: var(--text); padding: 13px; font: inherit; outline: none; transition: border-color .15s, box-shadow .15s;
    }
    textarea { min-height: 170px; resize: vertical; line-height: 1.55; }
    textarea:focus, select:focus { border-color: rgba(124,108,255,.75); box-shadow: 0 0 0 3px rgba(124,108,255,.16); }
    .row { display: grid; grid-template-columns: 1fr 160px; gap: 12px; margin-top: 14px; }
    .actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 16px; }
    button {
      font: inherit; font-weight: 600; cursor: pointer; color: #fff; border: 0; border-radius: 11px;
      padding: 12px 18px; background: linear-gradient(135deg, var(--accent), #5e4ee8);
      box-shadow: 0 10px 26px rgba(124,108,255,.28); transition: transform .12s, filter .15s;
    }
    button:hover { transform: translateY(-1px); filter: brightness(1.06); }
    button.secondary { background: rgba(255,255,255,.07); border: 1px solid var(--border); color: var(--muted); box-shadow: none; }
    .examples { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 12px; }
    .example {
      font: inherit; font-size: 12px; color: var(--muted); background: rgba(255,255,255,.04);
      border: 1px solid var(--border); border-radius: 999px; padding: 7px 11px; cursor: pointer;
    }
    .example:hover { color: var(--text); border-color: rgba(124,108,255,.55); }
    .error {
      margin-top: 16px; padding: 12px 14px; border-radius: 12px; font-size: 13px; line-height: 1.5;
      color: #ffc2ca; background: rgba(255,107,122,.08); border: 1px solid rgba(255,107,122,.35);
    }
    .result {
      margin-top: 18px; border: 1px dashed rgba(255,255,255,.16); border-radius: 16px;
      padding: 18px; background: rgba(0,0,0,.16);
    }
    .translation {
      direction: rtl; text-align: right; font-size: 27px; line-height: 1.9; white-space: pre-wrap;
      font-family: "Segoe UI", "Noto Naskh Arabic", Tahoma, sans-serif; min-height: 80px;
    }
    .meta { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 14px; }
    .badge { font-size: 11px; color: var(--muted); border: 1px solid var(--border); background: rgba(255,255,255,.05); border-radius: 999px; padding: 4px 9px; }
    .badge.good { color: var(--accent-2); border-color: rgba(34,195,166,.3); }
    .notice { margin-top: 12px; color: var(--warning); font-size: 12px; line-height: 1.55; }
    .meta-actions { display: flex; gap: 8px; margin-top: 14px; }
    .hint { color: var(--muted); font-size: 12px; line-height: 1.7; }
    code { background: rgba(255,255,255,.07); border: 1px solid var(--border); border-radius: 6px; padding: 2px 6px; font-size: 12px; }
    .kv { display: grid; grid-template-columns: auto 1fr; gap: 8px 14px; font-size: 12px; color: var(--muted); }
    .kv strong { color: var(--text); font-weight: 500; }
    .aside-section + .aside-section { margin-top: 26px; padding-top: 22px; border-top: 1px solid var(--border); }
  </style>
</head>
<body>
<div class="wrap">
  <header>
    <div class="brand">
      <div class="logo">د</div>
      <div>
        <h1>Darija Translator <span style="color:var(--muted);font-size:14px;font-weight:400">· PHP client</span></h1>
        <p class="sub">English → Moroccan Darija through the secured REST API</p>
      </div>
    </div>
    <div class="pill <?= $online ? '' : 'offline' ?>">
      <span class="dot"></span>
      <?= $online ? 'API online' : 'API offline' ?>
    </div>
  </header>

  <div class="grid">
    <section class="card">
      <h2>Translate</h2>
      <form method="post" action="">
        <label for="text">Text to translate</label>
        <textarea id="text" name="text" placeholder="Type something or pick an example…" required><?= e($sourceText) ?></textarea>
        <div class="examples">
          <?php foreach ([
              'Good morning! How are you?',
              'I want to buy a ticket to Marrakech.',
              'Where is the train station?',
              'Thank you very much, my friend.',
              'I love Morocco.',
          ] as $example): ?>
            <button type="button" class="example" data-text="<?= e($example) ?>"><?= e($example) ?></button>
          <?php endforeach; ?>
        </div>
        <div class="row">
          <div>
            <label for="sourceLanguage">Source language</label>
            <select id="sourceLanguage" name="sourceLanguage">
              <?php foreach (['auto' => 'Auto-detect', 'English' => 'English', 'French' => 'French', 'Spanish' => 'Spanish', 'Arabic' => 'Arabic', 'German' => 'German'] as $value => $label): ?>
                <option value="<?= e($value) ?>" <?= $sourceLanguage === $value ? 'selected' : '' ?>><?= e($label) ?></option>
              <?php endforeach; ?>
            </select>
          </div>
          <div style="display:flex;align-items:flex-end">
            <button type="submit" style="width:100%">Translate</button>
          </div>
        </div>
      </form>

      <?php if ($error !== null): ?>
        <div class="error"><?= e($error) ?></div>
      <?php endif; ?>

      <div class="result">
        <?php if ($result !== null): ?>
          <div class="translation" id="translation" dir="rtl"><?= e($result['translation'] ?? '') ?></div>
          <div class="meta">
            <span class="badge <?= empty($result['fallback']) ? 'good' : '' ?>"><?= e($result['provider'] ?? '') ?></span>
            <span class="badge"><?= e((string) ($result['model'] ?? '')) ?></span>
            <span class="badge"><?= !empty($result['cached']) ? 'cached' : e((string) ($result['latencyMs'] ?? 0)) . ' ms' ?></span>
          </div>
          <?php if (!empty($result['notice'])): ?>
            <div class="notice"><?= e($result['notice']) ?></div>
          <?php endif; ?>
          <div class="meta-actions">
            <button type="button" class="secondary" id="copyBtn">Copy</button>
            <button type="button" class="secondary" id="speakBtn">Read aloud</button>
          </div>
        <?php else: ?>
          <div class="translation" style="color:var(--muted);font-size:14px;direction:ltr;text-align:left">
            The Darija translation will appear here.
          </div>
        <?php endif; ?>
      </div>
    </section>

    <aside class="card">
      <div class="aside-section">
        <h2>Service status</h2>
        <?php if ($online): ?>
          <div class="kv">
            <span>Status</span><strong><?= e((string) ($health['status'] ?? 'UP')) ?></strong>
            <span>Provider</span><strong><?= e((string) $provider) ?></strong>
            <span>Model</span><strong><?= e((string) $model) ?></strong>
            <span>Auth</span><strong><?= e((string) ($health['authentication'] ?? 'HTTP Basic')) ?></strong>
            <span>Base URL</span><strong><?= e((string) $config['base_url']) ?></strong>
          </div>
        <?php else: ?>
          <div class="error">Unable to reach <?= e((string) $config['base_url']) ?>: <?= e((string) $healthError) ?></div>
        <?php endif; ?>
      </div>

      <div class="aside-section">
        <h2>Configuration</h2>
        <p class="hint">
          The PHP server talks to the API with <code>DARIJA_USERNAME</code> /
          <code>DARIJA_PASSWORD</code> and never exposes them to the browser.
          Set <code>DARIJA_BASE_URL</code> to target another deployment.
        </p>
      </div>

      <div class="aside-section">
        <h2>cURL equivalent</h2>
        <p class="hint">
          <code>curl -u darija:darija123 -H "Content-Type: application/json" -d '{"text":"Hello"}' <?= e((string) $config['base_url']) ?>/api/translator/translate</code>
        </p>
      </div>
    </aside>
  </div>
</div>

<script>
  document.querySelectorAll('.example').forEach((button) => {
    button.addEventListener('click', () => {
      const textarea = document.getElementById('text');
      textarea.value = button.dataset.text || '';
      textarea.focus();
    });
  });

  const copyBtn = document.getElementById('copyBtn');
  const translation = document.getElementById('translation');
  if (copyBtn && translation) {
    copyBtn.addEventListener('click', async () => {
      try {
        await navigator.clipboard.writeText(translation.textContent || '');
        copyBtn.textContent = 'Copied!';
        setTimeout(() => { copyBtn.textContent = 'Copy'; }, 1400);
      } catch (error) {
        copyBtn.textContent = 'Copy failed';
      }
    });
  }

  const speakBtn = document.getElementById('speakBtn');
  if (speakBtn && translation) {
    speakBtn.addEventListener('click', () => {
      if (!('speechSynthesis' in window)) {
        speakBtn.textContent = 'No speech support';
        return;
      }
      window.speechSynthesis.cancel();
      const utterance = new SpeechSynthesisUtterance(translation.textContent || '');
      utterance.lang = 'ar-MA';
      utterance.rate = 0.92;
      const voice = window.speechSynthesis.getVoices().find((item) => /^ar([-_]|$)/i.test(item.lang));
      if (voice) {
        utterance.voice = voice;
      }
      window.speechSynthesis.speak(utterance);
    });
  }
</script>
</body>
</html>
