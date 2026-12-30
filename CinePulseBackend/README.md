# CinePulse Backend

Clean Spring Boot movie news application built from the reference NewsAPI / CinePulse backend.

## Purpose
- Fetches movie news from high-quality RSS feeds (ScreenRant, Collider, Deadline, Variety, Hollywood Reporter)
- Rephrases titles and generates ~60-word summaries using Gemini
- Pulls movie trailers from MovieFone RSS
- Generates trivia and upcoming movie lists via Gemini
- Fetches daily recommendations from RapidAPI (Rotten Tomatoes)
- Writes all data to Firebase Realtime Database

## Schedules
- News: every 30 minutes
- Trailers: every 12 hours
- Trivia & Recommendations: daily
- Upcoming movies: weekly
- Cleanup: 02:00 UTC

## Configuration
Secrets in `src/main/resources/application.properties`:
- `gemini.api.key`
- `rapid.api.key`

Firebase database URL and `serviceAccountKey.json` are preserved from the original.

## Run
```bash
./mvnw spring-boot:run
```

Port: 8095

## Structure
- `rss` – News and Trailer services + models
- `gemini` – Gemini client and prompts
- `firebase` – Writer and schedulers
- `rapidapi` – Daily recommendations connector
- `model` – Recommendation models
