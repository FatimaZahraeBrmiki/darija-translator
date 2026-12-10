<?php

declare(strict_types=1);

/**
 * PHP client configuration.
 *
 * Override with environment variables (recommended) or edit the defaults for a local demo.
 * Never commit real production credentials.
 */
return [
    'base_url' => rtrim(getenv('DARIJA_BASE_URL') ?: 'http://localhost:8080', '/'),
    'username' => getenv('DARIJA_USERNAME') ?: 'darija',
    'password' => getenv('DARIJA_PASSWORD') ?: 'darija123',
    'timeout' => (int) (getenv('DARIJA_TIMEOUT') ?: 45),
];
