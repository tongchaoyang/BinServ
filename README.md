# BinServ: BIN lookup service for credit and debit cards (Java, Spring Boot)

BinServ is a **BIN lookup** microservice. Given a credit or debit card number, it
returns the card's **Bank Identification Number (BIN)** record: the issuing bank, country, card
network (Visa, Mastercard, Discover, American Express), and whether the card is credit, debit or
prepaid. BINs are also called **IINs** (Issuer Identification Numbers).

The BIN data comes from the **Fiserv BIN file**, which Fiserv updates weekly. BinServ downloads it
over SFTP, parses its fixed-width records, and answers lookups from memory with a binary search, in
well under a microsecond per lookup.

Built with **Java 25**, **Spring Boot 4.2** and Maven.

Copyright is reserved for the author.

## Features

- **Card BIN lookup** by full card number (12 to 19 digits) or card prefix (6 to 11 digits)
- **Issuer details**: bank name, ISO country code, card network, credit / debit / prepaid, card number length
- **BIN ranges** of any prefix length (4 to 13 digits in practice), compared as text so leading zeros are kept
- **Automatic weekly updates** from Fiserv over SFTP, downloading only when a newer file is available
- **Fast**: the whole BIN table is held in memory and searched with binary search
- **Card numbers stay out of logs**: full card numbers are sent in the request body, not the URL (see below)
- **Resilient**: works offline from the last downloaded file, retries failed downloads with exponential
  back-off, and rejects incomplete or out-of-order files
- Health, liveness and readiness probes for **Docker** and **Kubernetes**

## Quick start

    ./mvnw spring-boot:run

Run the tests:

    ./mvnw test

## BIN lookup API

### Look up a card number

`POST /api/v1/bins/lookup`

    curl -X POST http://localhost:8080/api/v1/bins/lookup \
         -H 'Content-Type: application/json' \
         -d '{"cardNumber": "4111 1111 1111 1111"}'

The card number may contain spaces or dashes. Returns `200` with the BIN record, `400` if the number
isn't 12 to 19 digits, or `404` if no BIN range matches. To avoid exposing card numbers, the lookup
uses HTTP POST instead of GET: the number is sent in the body, so it stays out of URLs and access logs.

Example response (made-up data; `fields` abridged):

```json
{
  "lowPrefix": "411111",
  "highPrefix": "411111",
  "prefixLength": 6,
  "cardNumberLength": 16,
  "maxCardNumberLength": 16,
  "bankName": "EXAMPLE BANK, N.A.",
  "country": "USA",
  "networkCode": "V",
  "cardTypeCode": "CC",
  "currencyCode": "840",
  "lastUpdated": "2026-11-23",
  "fields": { "lowPrefix": "411111", "highPrefix": "411111", "field101": "X", "...": "..." },
  "fundingType": "CREDIT",
  "network": "VISA"
}
```

`fields` holds every field of the Fiserv record by name, including ones not yet mapped to a property.

### Other endpoints

- `GET /api/v1/bins/{prefix}`: the BIN record for a 6 to 11 digit card prefix (`404` if none)
- `GET /api/v1/bins/status`: how many BIN records are loaded, the file date, and which file they came from
- `GET /api/v1/ping`: service status
- `GET /actuator/health`: health check, plus `/actuator/health/liveness` and `/actuator/health/readiness`

## How the Fiserv BIN file is kept up to date

At startup the service loads the newest BIN file in `./data/bin`; only if there is none, or it can't be
read, does it download one from Fiserv over SFTP. If that download fails, it retries after 1 minute,
doubling the wait each time up to 1 hour (`BIN_RETRY_INITIAL_DELAY`, `BIN_RETRY_MAX_DELAY`), until a
download succeeds. From then on it checks Fiserv every 7 days, counted from startup
(`BIN_CHECK_INTERVAL`, e.g. `7d`), and downloads the newest file only if it was modified after the one
in use. Downloaded files keep the server's modification time, so this works across restarts.

### Configuration

    export FISERV_SFTP_HOST=sftp.example.com
    export FISERV_SFTP_USERNAME=...
    export FISERV_SFTP_PRIVATE_KEY=~/.ssh/fiserv_id_rsa    # and/or FISERV_SFTP_PASSWORD
    export FISERV_SFTP_REMOTE_DIR=/outbound
    export FISERV_SFTP_FILE_PATTERN='BIN_*.txt'           # newest match is downloaded

The server's host key must be in `~/.ssh/known_hosts` (or `FISERV_SFTP_KNOWN_HOSTS`); unknown or
changed host keys are rejected. To add it: `ssh-keyscan -p 22 sftp.example.com >> ~/.ssh/known_hosts`,
then check its fingerprint with Fiserv. RSA, ECDSA and Ed25519 keys are supported.

Files are saved to `./data/bin/bin-YYYY-MM-DD.txt` (`BIN_DATA_DIR` to change). If a download fails or
the file can't be parsed, the loaded list stays in use and the bad file is not kept.

### Fiserv BIN file format

The file is fixed-width, 250 characters per line: an `H` header with the file date, one `D` record
per BIN prefix or prefix range, and a `T` trailer with the record count. Records are sorted by low
prefix as text, which the lookup's binary search relies on. Field positions are in
`BinRecordLayout`; they were worked out from a sample file, so fields whose meaning isn't known yet
are named by position (`field101`) and kept in `Bin.fields()`. A file with no trailer, a wrong record
count, or records out of order is rejected.

## Docker

    ./mvnw package
    docker build -t bin-service .
    docker run -p 8080:8080 bin-service
