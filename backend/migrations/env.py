"""Use the application's DATABASE_URL for CLI and startup migrations."""
from alembic import context
from app.database import Base, engine
from app import models


def migrate(connection):
    context.configure(connection=connection, target_metadata=Base.metadata)
    with context.begin_transaction():
        context.run_migrations()


connection = context.config.attributes.get("connection")
if connection is None:
    with engine.begin() as connection:
        migrate(connection)
else:
    migrate(connection)
