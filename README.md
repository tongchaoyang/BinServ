# bin-service

Spring Boot 4.2 microservice (Java 25, Maven).

## Run

    ./mvnw spring-boot:run

## Test

    ./mvnw test

## Endpoints

- `GET /api/v1/ping`: service status
- `POST /api/v1/bins/lookup` with `{"cardNumber": "4111 1111 1111 1111"}`: the BIN record for a 12 to 19 digit
  card number (spaces and dashes allowed). 400 if invalid, 404 if no range matches. The number is sent
  in the body so it stays out of access logs.
- `GET /api/v1/bins/{prefix}`: the BIN record for a 6 to 11 digit card prefix (404 if none)
- `GET /api/v1/bins/status`: how many records are loaded, the file date, when it was loaded, and from which file
- `GET /actuator/health`: health check, plus `/actuator/health/liveness` and `/readiness`

## BIN file

The service downloads Fiserv's BIN file over SFTP weekly (Mondays 06:00 Pacific by default, and at
startup), parses it into `BIN` objects and keeps the latest list in memory. Set:

    export FISERV_SFTP_HOST=sftp.example.com
    export FISERV_SFTP_USERNAME=...
    export FISERV_SFTP_PRIVATE_KEY=~/.ssh/fiserv_id_rsa    # and/or FISERV_SFTP_PASSWORD
    export FISERV_SFTP_REMOTE_DIR=/outbound
    export FISERV_SFTP_FILE_PATTERN='BIN_*.txt'           # newest match is downloaded

The server's host key must be in `~/.ssh/known_hosts` (or `FISERV_SFTP_KNOWN_HOSTS`); unknown or
changed host keys are rejected. To add it: `ssh-keyscan -p 22 sftp.example.com >> ~/.ssh/known_hosts`,
then check its fingerprint with Fiserv.

Files are saved to `./data/bin/bin-YYYY-MM-DD.txt` (`BIN_DATA_DIR` to change). If a download fails,
the previous list stays loaded; at startup the newest saved file is used instead.

The file is fixed-width, 250 characters per line: an `H` header with the file date, one `D` record
per prefix or prefix range, and a `T` trailer with the record count. Field positions are in
`BinRecordLayout`; they were worked out from a sample file, so fields whose meaning isn't known yet
are named by position (`field101`) and kept in `BIN.fields()`. A file with no trailer is rejected
as incomplete.

## Docker

    ./mvnw package
    docker build -t bin-service .
    docker run -p 8080:8080 bin-service
