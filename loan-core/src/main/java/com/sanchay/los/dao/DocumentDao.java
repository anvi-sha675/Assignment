package com.sanchay.los.dao;

import com.sanchay.los.model.ApplicationDocument;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public class DocumentDao {
    private static final RowMapper<ApplicationDocument> MAPPER = rs -> new ApplicationDocument(rs.getLong("document_id"),
            rs.getLong("application_id"), rs.getString("doc_type"), rs.getString("file_name"), rs.getString("storage_path"),
            rs.getString("content_type"), rs.getLong("size_bytes"), rs.getString("sha256"),
            Jdbc.localDateTime(rs, "created_at"), rs.getString("created_by"));

    public long insert(Connection c, long applicationId, String docType, String fileName, String storagePath,
                       String contentType, long size, String sha256, LocalDateTime at, String user) throws SQLException {
        return Jdbc.insert(c, """
                INSERT INTO application_document (application_id, doc_type, file_name, storage_path, content_type,
                                                  size_bytes, sha256, created_at, created_by)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
                """, applicationId, docType, fileName, storagePath, contentType, size, sha256, at, user);
    }

    public Optional<ApplicationDocument> find(Connection c, long applicationId, String docType) throws SQLException {
        return Jdbc.queryOne(c, "SELECT * FROM application_document WHERE application_id = ? AND doc_type = ?",
                MAPPER, applicationId, docType);
    }

    public List<ApplicationDocument> findByApplication(Connection c, long applicationId) throws SQLException {
        return Jdbc.query(c, "SELECT * FROM application_document WHERE application_id = ? ORDER BY created_at",
                MAPPER, applicationId);
    }
}
