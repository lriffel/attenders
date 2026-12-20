FROM python:3.12-slim

WORKDIR /app

COPY requirements.txt .
RUN pip install --no-cache-dir -r requirements.txt

COPY app ./app
COPY serve.py wsgi.py ./

ENV DATA_DIR=/data
ENV DATABASE_PATH=/data/attenders.db
ENV BACKUP_DIR=/backup
ENV HOST=0.0.0.0
ENV PORT=8080

EXPOSE 8080

VOLUME ["/data", "/backup"]

CMD ["python", "serve.py"]
