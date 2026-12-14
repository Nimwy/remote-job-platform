#!/usr/bin/env python3
"""
Migrate dữ liệu từ DB Python cũ (schema remoteit) sang 2 DB mới.

Chạy trong container Python cùng network với Postgres:
  OLD_DB=legacy AUTH_DB=auth_service_staging JOB_DB=job_service_staging \
  DB_HOST=db DB_USER=remotejob DB_PASSWORD=... python migrate.py

Yêu cầu: auth/job DB đã chạy Flyway (schema mới tồn tại).
Sessions cũ không migrate; user phải đăng nhập lại.
"""
import os
import sys

import psycopg2
from psycopg2.extras import execute_values

DB_HOST = os.environ.get("DB_HOST", "127.0.0.1")
DB_PORT = int(os.environ.get("DB_PORT", "5432"))
DB_USER = os.environ["DB_USER"]
DB_PASSWORD = os.environ["DB_PASSWORD"]
OLD_DB = os.environ.get("OLD_DB", "legacy")
AUTH_DB = os.environ.get("AUTH_DB", "auth_service")
JOB_DB = os.environ.get("JOB_DB", "job_service")

CONTACT_CHANNELS = {"zalo", "telegram", "linkedin", "phone", "email"}
CURRENCIES = {"VND", "USD", "EUR", "SGD", "JPY", "GBP"}


def connect(dbname):
    conn = psycopg2.connect(
        host=DB_HOST, port=DB_PORT, dbname=dbname, user=DB_USER, password=DB_PASSWORD
    )
    conn.autocommit = False
    return conn


def rows(cur, sql):
    cur.execute(sql)
    return cur.fetchall()


def insert_many(cur, table, columns, data):
    if not data:
        return 0
    placeholders = ",".join(["%s"] * len(columns))
    sql = f"INSERT INTO {table} ({','.join(columns)}) VALUES ({placeholders})"
    cur.executemany(sql, data)
    return len(data)


def reset_sequence(cur, table):
    cur.execute(
        f"SELECT setval(pg_get_serial_sequence('{table}', 'id'), "
        f"COALESCE(MAX(id), 1), MAX(id) IS NOT NULL) FROM {table}"
    )


def migrate_users(old, auth):
    with old.cursor() as cur:
        users = rows(
            cur,
            """
            SELECT id, role, name, email, password_hash, google_id, company_name,
                   avatar, status, created_at, updated_at
              FROM users
             ORDER BY id
            """,
        )

    data = []
    for (uid, role, name, email, password_hash, google_id, company, avatar,
         status, created_at, updated_at) in users:
        role_value = (role or "hr").upper()
        status_value = (status or "pending").upper()
        if role_value not in {"HR", "ADMIN"}:
            raise SystemExit(f"role lạ ở user {uid}: {role}")
        if status_value not in {"PENDING", "ACTIVE", "BLOCKING", "BLOCKED", "UNBLOCKING"}:
            raise SystemExit(f"status lạ ở user {uid}: {status}")
        data.append(
            (uid, role_value, name, email, password_hash, google_id, company,
             avatar, status_value, 0, created_at, updated_at)
        )

    with auth.cursor() as cur:
        inserted = insert_many(
            cur,
            "users",
            ["id", "role", "name", "email", "password_hash", "google_id",
             "company_name", "avatar", "status", "profile_version",
             "created_at", "updated_at"],
            data,
        )
        reset_sequence(cur, "users")
    auth.commit()
    print(f"auth.users: {inserted}")
    return users


def migrate_contacts(old, auth, job, users):
    with old.cursor() as cur:
        contacts = rows(
            cur,
            "SELECT id, user_id, channel, value, created_at, updated_at "
            "FROM user_contacts ORDER BY id",
        )

    seen = set()
    auth_data = []
    job_data = []
    hr_ids = {row[0] for row in users if (row[1] or "hr").lower() == "hr"}
    for (cid, user_id, channel, value, created_at, updated_at) in contacts:
        channel = (channel or "").lower()
        if channel not in CONTACT_CHANNELS:
            raise SystemExit(f"channel lạ ở contact {cid}: {channel}")
        key = (user_id, channel)
        if key in seen:
            continue
        seen.add(key)
        auth_data.append((cid, user_id, channel, value, created_at, updated_at))
        if user_id in hr_ids:
            job_data.append((user_id, channel, value, created_at, updated_at))

    with auth.cursor() as cur:
        inserted = insert_many(
            cur,
            "user_contacts",
            ["id", "user_id", "channel", "value", "created_at", "updated_at"],
            auth_data,
        )
        reset_sequence(cur, "user_contacts")
    auth.commit()

    with job.cursor() as cur:
        inserted_job = insert_many(
            cur,
            "hr_profile_contacts",
            ["hr_user_id", "channel", "value", "created_at", "updated_at"],
            job_data,
        )
    job.commit()
    print(f"user_contacts: auth={inserted}, hr_profile_contacts={inserted_job}")


def migrate_catalog(old, job):
    with old.cursor() as cur:
        categories = rows(
            cur,
            "SELECT id, name, slug, sort_order, is_active FROM categories ORDER BY id",
        )
        tags = rows(cur, "SELECT id, name, slug, is_active FROM tags ORDER BY id")

    with job.cursor() as cur:
        c = insert_many(
            cur,
            "categories",
            ["id", "name", "slug", "sort_order", "is_active"],
            categories,
        )
        t = insert_many(cur, "tags", ["id", "name", "slug", "is_active"], tags)
        reset_sequence(cur, "categories")
        reset_sequence(cur, "tags")
    job.commit()
    print(f"categories: {c}, tags: {t}")


def migrate_profiles(old, job, users):
    hr_users = [row for row in users if (row[1] or "hr").lower() == "hr"]
    profile_data = []
    for (uid, _role, name, _email, _password_hash, _google_id, company,
         _avatar, status, _created_at, _updated_at) in hr_users:
        status_value = (status or "pending").upper()
        if status_value not in {"PENDING", "ACTIVE", "BLOCKED"}:
            status_value = "BLOCKED" if status_value in {"BLOCKING", "UNBLOCKING"} else "PENDING"
        profile_data.append((uid, (company or name), status_value, 0))

    with job.cursor() as cur:
        inserted = insert_many(
            cur,
            "hr_profiles",
            ["hr_user_id", "company_name", "account_status", "profile_version"],
            profile_data,
        )
    job.commit()
    print(f"hr_profiles: {inserted}")


def migrate_jobs(old, job):
    with old.cursor() as cur:
        jobs = rows(
            cur,
            """
            SELECT id, hr_id, category_id, title, slug, job_type, location,
                   timezone, salary_min, salary_max, currency, description,
                   requirements, status, rejection_reason, views, expires_at,
                   created_at, updated_at
              FROM jobs ORDER BY id
            """,
        )
        job_tags = rows(cur, "SELECT job_id, tag_id FROM job_tags ORDER BY job_id, tag_id")
        views = rows(
            cur,
            "SELECT id, job_id, visitor_key, viewed_at FROM job_views ORDER BY id",
        )

    job_types = {"fulltime", "parttime", "freelance", "contract"}
    job_statuses = {"draft", "pending", "approved", "rejected", "closed", "hidden", "expired"}
    job_data = []
    for (jid, hr_id, category_id, title, slug, job_type, location, timezone,
         salary_min, salary_max, currency, description, requirements, status,
         rejection_reason, views_count, expires_at, created_at, updated_at) in jobs:
        job_type_value = (job_type or "").lower()
        status_value = (status or "").lower()
        if job_type_value not in job_types:
            raise SystemExit(f"job_type lạ ở job {jid}: {job_type}")
        if status_value not in job_statuses:
            raise SystemExit(f"status lạ ở job {jid}: {status}")
        currency_value = (currency or "").upper() or None
        if currency_value not in CURRENCIES:
            currency_value = None
        job_data.append(
            (jid, hr_id, category_id, title, slug, job_type_value, location, timezone,
             salary_min, salary_max, currency_value, description, requirements,
             status_value, rejection_reason, views_count, expires_at, created_at, updated_at)
        )

    seen_views = set()
    view_data = []
    for (vid, job_id, visitor_key, viewed_at) in views:
        key = (job_id, visitor_key)
        if key in seen_views:
            continue
        seen_views.add(key)
        view_data.append((vid, job_id, visitor_key, viewed_at))

    with job.cursor() as cur:
        j = insert_many(
            cur,
            "jobs",
            ["id", "hr_user_id", "category_id", "title", "slug", "job_type",
             "location", "timezone", "salary_min", "salary_max", "currency",
             "description", "requirements", "status", "rejection_reason",
             "views", "expires_at", "created_at", "updated_at"],
            job_data,
        )
        jt = insert_many(cur, "job_tags", ["job_id", "tag_id"], job_tags)
        v = insert_many(
            cur,
            "job_views",
            ["id", "job_id", "visitor_key", "viewed_at"],
            view_data,
        )
        reset_sequence(cur, "jobs")
        reset_sequence(cur, "job_views")
    job.commit()
    print(f"jobs: {j}, job_tags: {jt}, job_views: {v}")


def verify(old, auth, job):
    checks = [
        (old, "users", None),
        (old, "jobs", None),
        (old, "categories", None),
        (old, "tags", None),
        (old, "job_views", None),
        (auth, "users", "users"),
        (auth, "user_contacts", "user_contacts"),
        (job, "categories", "categories"),
        (job, "tags", "tags"),
        (job, "hr_profiles", "hr_profiles"),
        (job, "hr_profile_contacts", "hr_profile_contacts"),
        (job, "jobs", "jobs"),
        (job, "job_tags", "job_tags"),
        (job, "job_views", "job_views"),
    ]
    for conn, table, label in checks:
        with conn.cursor() as cur:
            cur.execute(f"SELECT count(*) FROM {table}")
            print(f"  {label or table}: {cur.fetchone()[0]}")

    with job.cursor() as cur:
        cur.execute(
            "SELECT count(*) FROM jobs j LEFT JOIN hr_profiles p "
            "ON p.hr_user_id = j.hr_user_id WHERE p.hr_user_id IS NULL"
        )
        orphans = cur.fetchone()[0]
    if orphans:
        raise SystemExit(f"Có {orphans} job không có hr_profile")
    print("verify: không có job mồ côi")


def main():
    old = connect(OLD_DB)
    auth = connect(AUTH_DB)
    job = connect(JOB_DB)
    try:
        users = migrate_users(old, auth)
        migrate_contacts(old, auth, job, users)
        migrate_catalog(old, job)
        migrate_profiles(old, job, users)
        migrate_jobs(old, job)
        verify(old, auth, job)
    except Exception:
        auth.rollback()
        job.rollback()
        raise
    finally:
        old.close()
        auth.close()
        job.close()
    print("Migration OK")


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"MIGRATION FAILED: {exc}", file=sys.stderr)
        raise
