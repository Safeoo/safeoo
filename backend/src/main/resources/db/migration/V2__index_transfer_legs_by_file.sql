CREATE INDEX ix_txn_transfer_file_ref ON inventory_txn (file_id, ref_no)
WHERE txn_type IN ('TRANSFER_OUT', 'TRANSFER_IN') AND ref_no IS NOT NULL;
