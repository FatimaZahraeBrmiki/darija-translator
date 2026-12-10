<?php

declare(strict_types=1);

/**
 * Small cURL client for the Darija Translator REST API.
 *
 * PHP 8.0+ with the cURL extension. No third-party dependency.
 */
final class DarijaApiException extends RuntimeException
{
    public function __construct(
        string $message,
        public int $status = 0,
        public string $errorCode = 'CLIENT_ERROR'
    ) {
        parent::__construct($message);
    }
}

final class DarijaClient
{
    private string $baseUrl;
    private string $username;
    private string $password;
    private int $timeout;

    public function __construct(string $baseUrl, string $username, string $password, int $timeout = 45)
    {
        $this->baseUrl = rtrim($baseUrl, '/');
        $this->username = $username;
        $this->password = $password;
        $this->timeout = max(5, $timeout);
    }

    public function health(): array
    {
        return $this->request('GET', '/health');
    }

    public function info(): array
    {
        return $this->request('GET', '/api/translator/info');
    }

    /**
     * @return array{translation: string, provider: string, model: string, cached: bool, latencyMs: int, notice: ?string}
     */
    public function translate(string $text, string $sourceLanguage = 'auto'): array
    {
        return $this->request('POST', '/api/translator/translate', [
            'text' => $text,
            'sourceLanguage' => $sourceLanguage,
        ]);
    }

    private function request(string $method, string $path, ?array $payload = null): array
    {
        if (!function_exists('curl_init')) {
            throw new DarijaApiException('The PHP cURL extension is required.', 0, 'CURL_MISSING');
        }

        $handle = curl_init($this->baseUrl . $path);
        if ($handle === false) {
            throw new DarijaApiException('Unable to initialise cURL.', 0, 'CURL_INIT_FAILED');
        }

        $headers = [
            'Accept: application/json',
            'Authorization: Basic ' . base64_encode($this->username . ':' . $this->password),
        ];

        $options = [
            CURLOPT_RETURNTRANSFER => true,
            CURLOPT_CONNECTTIMEOUT => min(10, $this->timeout),
            CURLOPT_TIMEOUT => $this->timeout,
            CURLOPT_FOLLOWLOCATION => false,
            CURLOPT_HTTPHEADER => $headers,
            CURLOPT_USERAGENT => 'DarijaTranslatorPHP/1.0',
        ];

        if ($method === 'POST') {
            $headers[] = 'Content-Type: application/json; charset=utf-8';
            $options[CURLOPT_HTTPHEADER] = $headers;
            $options[CURLOPT_POST] = true;
            $options[CURLOPT_POSTFIELDS] = json_encode($payload ?? [], JSON_UNESCAPED_UNICODE | JSON_THROW_ON_ERROR);
        }

        curl_setopt_array($handle, $options);
        $raw = curl_exec($handle);
        $curlError = curl_error($handle);
        $status = (int) curl_getinfo($handle, CURLINFO_RESPONSE_CODE);
        curl_close($handle);

        if ($raw === false) {
            throw new DarijaApiException(
                $curlError !== '' ? 'Connection failed: ' . $curlError : 'Connection failed.',
                0,
                'NETWORK_ERROR'
            );
        }

        $data = json_decode($raw, true);
        if (!is_array($data)) {
            throw new DarijaApiException(
                'The service returned a non-JSON response (HTTP ' . $status . ').',
                $status,
                'INVALID_RESPONSE'
            );
        }

        if ($status < 200 || $status >= 300) {
            $message = isset($data['message']) && is_string($data['message'])
                ? $data['message']
                : 'The service returned HTTP ' . $status . '.';
            $code = isset($data['code']) && is_string($data['code']) ? $data['code'] : 'HTTP_ERROR';
            throw new DarijaApiException($message, $status, $code);
        }

        return $data;
    }
}
