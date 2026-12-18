package com.example.debitcard.application.handler;

import com.example.debitcard.application.DocumentCatalog.Document;
import com.example.debitcard.application.InvalidPayloadException;
import com.example.debitcard.application.InvalidPayloadException.FieldProblem;
import com.example.debitcard.application.command.DocumentFields;
import com.example.debitcard.domain.DocumentAcceptance;

import java.util.ArrayList;
import java.util.List;

/** The client must echo the current document's id, version and SHA-256; otherwise 400 at the field. */
final class DocumentChecks {

    private DocumentChecks() {
    }

    static void requireCurrent(DocumentFields sent, Document current) {
        List<FieldProblem> problems = new ArrayList<>();
        if (!current.id().equals(sent.documentId())) {
            problems.add(new FieldProblem("/data/documentId", "is not the document required for this step"));
        }
        if (!current.version().equals(sent.documentVersion())) {
            problems.add(new FieldProblem("/data/documentVersion", "is not the current version of the document"));
        }
        if (!current.sha256().equals(sent.documentDigest())) {
            problems.add(new FieldProblem("/data/documentDigest", "does not match the SHA-256 of the document version"));
        }
        if (!problems.isEmpty()) {
            throw new InvalidPayloadException("The document data does not match the current document.", problems);
        }
    }

    static DocumentAcceptance acceptance(DocumentFields sent) {
        return new DocumentAcceptance(sent.documentId(), sent.documentVersion(), sent.documentDigest());
    }
}
