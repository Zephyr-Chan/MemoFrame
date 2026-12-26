FROM python:3.12-slim
WORKDIR /app
COPY community.py .
RUN mkdir /data && chown 10001:10001 /data
USER 10001:10001
ENV PYTHONUNBUFFERED=1
EXPOSE 8765
CMD ["python", "community.py", "--host", "0.0.0.0", "--port", "8765", "--db", "/data/community.sqlite3"]
