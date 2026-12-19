"""Track profile lifecycle and single-use, client-bound tool approvals."""
from alembic import op
import sqlalchemy as sa

revision = "002"
down_revision = "001"


def upgrade():
    op.add_column("applications", sa.Column("active", sa.Boolean(), nullable=False, server_default=sa.true()))
    with op.batch_alter_table("approval_requests") as batch:
        batch.add_column(sa.Column("tool_name", sa.String(40)))
        batch.add_column(sa.Column("application_id", sa.Integer()))
        batch.add_column(sa.Column("client_id", sa.Integer()))
        batch.add_column(sa.Column("consumed_at", sa.DateTime(timezone=True)))
        batch.create_foreign_key("fk_request_app", "applications", ["application_id"], ["id"])
        batch.create_foreign_key("fk_request_client", "clients", ["client_id"], ["id"])


def downgrade():
    with op.batch_alter_table("approval_requests") as batch:
        for name in ("fk_request_app", "fk_request_client"):
            batch.drop_constraint(name, type_="foreignkey")
        for name in ("tool_name", "application_id", "client_id", "consumed_at"):
            batch.drop_column(name)
    op.drop_column("applications", "active")
