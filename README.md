![Keycloak URL Shortener](.github/assets/banner.png)

[![build](https://github.com/cloud-iam/Keycloak-URL-Shortener/actions/workflows/build.yml/badge.svg)](https://github.com/cloud-iam/Keycloak-URL-Shortener/actions/workflows/build.yml)
[![OpenSSF Scorecard](https://api.scorecard.dev/projects/github.com/cloud-iam/Keycloak-URL-Shortener/badge)](https://scorecard.dev/viewer/?uri=github.com/cloud-iam/Keycloak-URL-Shortener)
[![license](https://img.shields.io/badge/license-Apache%202.0-blue)](LICENSE)
[![keycloak](https://img.shields.io/badge/Keycloak-26.8.3%2B-4d4d4d)](https://www.keycloak.org)

> [!NOTE]
> 🎄 This extension is part of the [Cloud-IAM Advent Calendar](https://www.cloud-iam.com/advent-calendar): one new
> open-source Keycloak extension every week until December 24th. Check it out for the next ones!

**Short links in Keycloak's emails.** Password reset, email verification and "update your account" emails carry a
link of more than 1,000 characters. This extension replaces it with a short one, such as
`https://id.example.com/realms/demo/s/KajXurMU8oaAgqiNB43xwQ`, that leads to the same page.

No template to edit, nothing to configure in the realm: turn it on, and every email carrying an action link gets a
short one.

![The same Keycloak reset password email, without the extension (1,074-character link) and with it (59 characters)](.github/assets/email-before-after.png)

> [!TIP]
> Don't want to run Keycloak yourself? This extension is available on [Cloud-IAM](https://www.cloud-iam.com)'s
> managed Keycloak.

## Contents

- [Why](#why)
- [Features](#features)
- [How it works](#how-it-works)
- [Getting started](#getting-started)
  - [Installation](#installation)
  - [Setup](#setup)
  - [Try it locally](#try-it-locally)
- [Reference](#reference)
- [Security model](#security-model)
  - [Known limits](#known-limits)
- [Troubleshooting](#troubleshooting)
- [FAQ](#faq)
- [Build from source](#build-from-source)
- [Issues and contributions](#issues-and-contributions)
- [License](#license)

## Why

Keycloak's action links carry a signed token, the client and the login session in their query: often more than
1,000 characters. That breaks in places users depend on:

- **plain-text emails**, where the link wraps over several lines and some mail clients only make the first line
  clickable;
- **mail gateways** that rewrite or truncate long links, and spam filters that score them;
- **copy and paste**, from a phone, a support ticket or a chat, where part of the link gets lost;
- **email standards**: a line of an email can't exceed 998 characters (RFC 5322).


## Features

- **Every action email**: password reset, email verification, admin "update your account" emails, and any other
  email whose link opens Keycloak's action-token endpoint
- **Nothing to edit**: works at Keycloak's email-sending layer, so it applies to the built-in and your custom email
  templates alike, text and HTML
- **Same lifetime**: a short link expires with the action token it carries (5 minutes for a password reset, 12 hours
  for an admin email by default)
- **Only Keycloak's own links**: other links (your website, images, the account console) are left as they are, and
  a short link always leads back to the realm's action-token endpoint
- **Unguessable**: 128 random bits per link
- **Cluster-ready**: links are kept in Keycloak's own distributed cache: no database table, no extra service
- **Never blocks an email**: if a link can't be shortened, the email goes out with the original one
- **Themed**: an unknown or expired link shows an error page in your realm's login theme, in English and French

## How it works

```mermaid
sequenceDiagram
    participant K as Keycloak + extension
    participant C as Keycloak cache
    participant U as User
    K->>K: build the reset password email
    K->>K: find the realm's action links, check their token
    K->>C: store code → link query, until the token expires
    K-->>U: email with /realms/demo/s/{code}
    U->>K: open the short link
    K->>C: look up the code
    alt found
        K-->>U: 302 to the realm's action-token endpoint + stored query
    else unknown or expired
        K-->>U: 404, themed "invalid or expired" page
    end
```

The action-token endpoint then checks the token as usual: the short link only saves the user from carrying the
long one.

## Getting started

### Installation

You need **Keycloak 26.8.3 or later**, with SMTP configured in the realm (*Realm settings* > *Email*).

1. Download `keycloak-url-shortener-<version>.jar` from the
   [latest release](https://github.com/cloud-iam/Keycloak-URL-Shortener/releases).
2. Copy it into `$KEYCLOAK_HOME/providers/` (`/opt/keycloak/providers/` in the container image).
3. Make it Keycloak's default email sender (next section), run `kc.sh build` if you use optimized startup, then
   restart Keycloak.

You can verify the source of a jar with `gh attestation verify keycloak-url-shortener-<version>.jar --repo cloud-iam/Keycloak-URL-Shortener`.

With Docker:

```dockerfile
FROM quay.io/keycloak/keycloak:26.8.4
COPY keycloak-url-shortener-*.jar /opt/keycloak/providers/
RUN /opt/keycloak/bin/kc.sh build --spi-email-sender--provider-default=cloudiam-url-shortener
```

### Setup

The extension is an email sender: it shortens the links, then hands the email to Keycloak's built-in sender. Select
it as the **default** email sender, server-wide:

```bash
# Command line
--spi-email-sender--provider-default=cloudiam-url-shortener
# Environment variable
KC_SPI_EMAIL_SENDER__PROVIDER_DEFAULT=cloudiam-url-shortener
```

> [!IMPORTANT]
> Use `provider-default`, not `provider`. `--spi-email-sender--provider` makes Keycloak load *only* that sender, so
> the built-in one the extension hands emails to is missing, and every email fails with *Default email sender
> provider 'default' is not available*.

That's all: there is no realm setting. To change how long links live, change the action token lifespans in
*Realm settings* > *Tokens* > *Action tokens*: a short link always expires with the token it carries.

### Try it locally

[Mailpit](https://mailpit.axllent.org) catches the emails and shows them in a web page:

```bash
mvn package -DskipTests   # or download the jar from the releases

docker network create shortener-demo
docker run -d --rm --name mailpit --network shortener-demo -p 8025:8025 axllent/mailpit
docker run --rm --name keycloak --network shortener-demo -p 8080:8080 \
  -e KC_BOOTSTRAP_ADMIN_USERNAME=admin -e KC_BOOTSTRAP_ADMIN_PASSWORD=admin \
  -e KC_SPI_EMAIL_SENDER__PROVIDER_DEFAULT=cloudiam-url-shortener \
  -v "$PWD"/target/keycloak-url-shortener-1.0.0-SNAPSHOT.jar:/opt/keycloak/providers/keycloak-url-shortener.jar \
  quay.io/keycloak/keycloak:26.8.4 start-dev
```

1. Open http://localhost:8080/admin (`admin` / `admin`) and create a realm `demo`.
2. *Realm settings* > *Email*: set a *From* address, host `mailpit`, port `1025`. In *Realm settings* > *Login*, turn
   on *Forgot password*.
3. Create a user with an email address.
4. Open http://localhost:8080/realms/demo/account, click *Forgot password?* and enter the user.
5. Open Mailpit at http://localhost:8025: the email's link is `http://localhost:8080/realms/demo/s/...`. Open it to
   land on Keycloak's "update password" page.

## Reference

| Provider | SPI | Id |
|---|---|---|
| Email sender | `emailSender` | `cloudiam-url-shortener` |
| Short link endpoint | `realm-restapi-extension` | `s`, served at `/realms/{realm}/s/{code}` |

**Shortened links**: links starting with the realm's action-token endpoint
(`{frontend URL}/realms/{realm}/login-actions/action-token?...`) whose `key` is an action token the realm signed and
that hasn't expired, up to 4 KB. Anything else is left as is.

**Storage**: Keycloak's single-use object store (the `actionTokens` Infinispan cache), under
`ciam-shorturl.{realm}:{code}`, until the action token expires. A short link can be opened several times until then.

**Message**: `shortLinkInvalidOrExpired`, shown on the 404 page, in English and French. Override it in a custom login
theme, or in *Realm settings* > *Localization*.

## Security model

- **No open redirect**: only the query of the realm's own action links is stored, and the redirect rebuilds the
  target from the realm's action-token endpoint. A short link can't lead anywhere else.
- **Only real action links**: a link is shortened only if its token is an action token signed by the realm, the
  check Keycloak itself runs when the link is opened. Text that only looks like one, such as a user attribute shown
  by a custom template, is left as is.
- **Unguessable**: 128 random bits per code, and malformed codes are refused before any lookup.
- **No longer than the token**: a short link expires with the action token it carries.
- **Nothing to leak**: the redirect and the 404 page send `Cache-Control: no-store` and `Referrer-Policy: no-referrer`;
  the extension never logs a code or a link, and never records them in events. The requested code is never echoed
  in the 404 page.
- **Realm-scoped**: a code from one realm can't be opened through another realm's endpoint.

### Known limits

> [!WARNING]
> - **The cache holds live links.** Until it expires, a cache entry is as good as the action token: anyone who can
>   read Keycloak's cache (heap dumps, an external Infinispan) can use it. Keycloak logs cache keys, codes
>   included, at `TRACE` level.
> - **Links are reusable until they expire, on purpose.** Email security scanners (Outlook Safe Links, Mimecast...)
>   open the links of an email before the user does, and would use up a single-use link. The action token keeps its
>   own rules: a password reset, once done, can't be done again.
> - **Set a fixed hostname.** Short links take their host from Keycloak's frontend URL, like Keycloak's own links:
>   set `hostname` so neither comes from the request.
> - **No rate limiting.** The short link endpoint is public, as the user isn't signed in yet. Rate-limit
>   `/realms/*/s/*` and the forgot password form at your reverse proxy.
> - **Renaming a realm** breaks its links that haven't expired yet.
> - **The cache write happens after the email is sent**, when Keycloak commits the request. If it fails, the email
>   has already left with a short link that doesn't work.

## Troubleshooting

| Message or symptom | Cause and fix |
|---|---|
| Emails fail with *Default email sender provider 'default' is not available* | The extension was selected with `provider` instead of `provider-default`: see [setup](#setup) |
| Links are not shortened | The extension isn't the default email sender (check the startup log for *URL shortener email sender initialised*), or the link isn't an action link of the realm sending the email |
| *This link is invalid or has expired* | The action token expired (5 minutes by default for a password reset): request a new email, or raise the lifespans in *Realm settings* > *Tokens* |
| Short links use the wrong host | Keycloak's hostname is wrong or not set: short links follow the frontend URL, like Keycloak's own links |
| Links stop working on some nodes | The cluster nodes don't share Keycloak's cache: check the Infinispan setup |

## FAQ

**Do I have to change my email templates?** No. The extension works at the email-sending layer, after the templates
are rendered, so built-in and custom templates alike get short links.

**Can I choose how long links live?** Yes, through Keycloak's action token lifespans (*Realm settings* > *Tokens*). A
short link never outlives its token.

**Does it work in a cluster?** Yes. Links are kept in Keycloak's distributed cache, so any node can open them.

**Does it shorten the other links of my emails?** No: only Keycloak's action links. Your website, logo or account
console links are left as they are.

**Why not a generic URL shortener service?** It would see every reset link and keep it on another server. This one
runs inside Keycloak, and a short link can only lead back to your realm.

## Build from source

Requires Java 21 and Docker (to run the integration tests):

```bash
mvn verify                          # build and run the tests
mvn package -DskipTests             # jar only: target/keycloak-url-shortener-*.jar
KEYCLOAK_VERSION=26.8.3 mvn verify  # test against a given Keycloak version
```

The integration tests run a real Keycloak with the extension and an SMTP server: admin and forgot password emails,
the text and HTML parts, links expiring with their token, and unknown codes.

## Issues and contributions

Bug reports and feature requests are welcome as [issues](https://github.com/cloud-iam/Keycloak-URL-Shortener/issues).
We don't accept pull requests for now.

Found a vulnerability? Please don't open an issue: see [SECURITY.md](SECURITY.md).

## License

[Apache License 2.0](LICENSE).

---

Built and maintained by [Cloud-IAM](https://www.cloud-iam.com), managed Keycloak.
Follow us on [LinkedIn](https://www.linkedin.com/company/cloudiam) and [X](https://x.com/cloud_iam_com).
