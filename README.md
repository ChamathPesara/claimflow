# ClaimFlow

Needs Java 21, Maven, Docker and Node 20.

    docker compose up -d
    cd backend && mvn spring-boot:run

Create the frontend once, from the repository root:

    npm create vite@5 frontend -- --template react-ts
    cd frontend && npm install && npm run dev

Never commit the client member file or any personal data.
