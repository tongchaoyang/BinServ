# bin-service

Global BIN lookup service. It's a microservice developed with Java 25 and Spring Boot 4.2 microservice. It tries to download a BIN file from Fiserv weekly if there is a new one. It serves looking up with bank card number as string and returning a BIN record as JSON object. To avoid exposing card number it uses HTTP POST instead of GET for the lookup operation. 

Copyright is reserved for the author.

## Run

    ./mvnw spring-boot:run

## Test

    ./mvnw test

## Endpoints

- `GET /api/v1/ping`: service status
- `POST /api/v1/bins/lookup` with `{"cardNumber": "4111 1111 1111 1111"}`: the BIN record for a 12 to 19 digit
  card number (spaces and dashes allowed). 400 if invalid, 404 if no range matches. The number is sent
  in the body so it stays out of access logs. Sample response: {"lowPrefix":"402722142","highPrefix":"402722142","prefixLength":9,"cardNumberLength":16,"maxCardNumberLength":16,"bankName":"Banco BAC San Jose S.A.","country":"CRI","networkCode":"V","cardTypeCode":"CC","currencyCode":null,"lastUpdated":"2022-02-06","fields":{"lowPrefix":"402722142","highPrefix":"402722142","prefixLength":"09","cardNumberLength":"16","bankName":"Banco BAC San Jose S.A.","country":"CRI","networkCode":"V","field101":"X","lastUpdated":"220206","field111":"","field113":"","field173":"","field175":"YYYYYYYYYYYY","field194":"","field195":"N","field196":"","field198":"N","field199":"","field201":"","field202":"","cardTypeCode":"CC","minCardNumberLength":"16","maxCardNumberLength":"16","field209":"","field210":"","currencyCode":"","field215":"","field238":"Y","field242":""},"fundingType":"CREDIT","network":"VISA"}
- `GET /api/v1/bins/{prefix}`: the BIN record for a 6 to 11 digit card prefix (404 if none)
- `GET /api/v1/bins/status`: how many records are loaded, the file date, and from which file
- `GET /actuator/health`: health check, plus `/actuator/health/liveness` and `/readiness`

## BIN file

At startup the service loads the newest BIN file in `./data/bin`; only if there is none, or it can't be
read, does it download one from Fiserv over SFTP. If that download fails, it retries after 1 minute,
doubling the wait each time up to 1 hour (`BIN_RETRY_INITIAL_DELAY`, `BIN_RETRY_MAX_DELAY`), until a
download succeeds. From then on it checks Fiserv every 7 days, counted
from startup (`BIN_CHECK_INTERVAL`, e.g. `7d`), and downloads the newest file only if it was modified
after the one in use. Downloaded files keep the server's modification time, so this works across
restarts. Set:

    export FISERV_SFTP_HOST=sftp.example.com
    export FISERV_SFTP_USERNAME=...
    export FISERV_SFTP_PRIVATE_KEY=~/.ssh/fiserv_id_rsa    # and/or FISERV_SFTP_PASSWORD
    export FISERV_SFTP_REMOTE_DIR=/outbound
    export FISERV_SFTP_FILE_PATTERN='BIN_*.txt'           # newest match is downloaded

The server's host key must be in `~/.ssh/known_hosts` (or `FISERV_SFTP_KNOWN_HOSTS`); unknown or
changed host keys are rejected. To add it: `ssh-keyscan -p 22 sftp.example.com >> ~/.ssh/known_hosts`,
then check its fingerprint with Fiserv.

Files are saved to `./data/bin/bin-YYYY-MM-DD.txt` (`BIN_DATA_DIR` to change). If a download fails or
the file can't be parsed, the loaded list stays in use and the bad file is not kept.

The file is fixed-width, 250 characters per line: an `H` header with the file date, one `D` record
per prefix or prefix range, and a `T` trailer with the record count. Field positions are in
`BinRecordLayout`; they were worked out from a sample file, so fields whose meaning isn't known yet
are named by position (`field101`) and kept in `BIN.fields()`. A file with no trailer is rejected
as incomplete.

## Docker

    ./mvnw package
    docker build -t bin-service .
    docker run -p 8080:8080 bin-service
