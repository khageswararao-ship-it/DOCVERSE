package tests

import (
	"testing"

	"docverse/backend/internal/workspace"
)

func TestWorkspaceRolesVersionsCommentsAndRevocation(t *testing.T) {
	mgr := workspace.NewManager(nil)

	ws, err := mgr.CreateWorkspace("owner@docverse.local", "Project Alpha")
	if err != nil {
		t.Fatalf("CreateWorkspace failed: %v", err)
	}

	if _, err := mgr.InviteMember(ws.ID, "owner@docverse.local", "editor@docverse.local", workspace.RoleEditor); err != nil {
		t.Fatalf("Invite editor failed: %v", err)
	}
	if _, err := mgr.InviteMember(ws.ID, "owner@docverse.local", "viewer@docverse.local", workspace.RoleViewer); err != nil {
		t.Fatalf("Invite viewer failed: %v", err)
	}

	// Viewer cannot upload documents
	if _, err := mgr.ShareDocument(ws.ID, "viewer@docverse.local", "", "Secret", "secret.pdf", "abc", 100, ""); err == nil {
		t.Fatalf("Expected viewer upload to be rejected")
	}

	// Editor can upload doc v1 and owner can update to v2
	doc, err := mgr.ShareDocument(ws.ID, "editor@docverse.local", "", "Contract", "contract.pdf", "hash1", 1024, "Initial draft")
	if err != nil {
		t.Fatalf("Editor upload failed: %v", err)
	}
	docV2, err := mgr.ShareDocument(ws.ID, "owner@docverse.local", doc.ID, "Contract", "contract.pdf", "hash2", 2048, "Signed final")
	if err != nil || docV2.CurrentVer != 2 {
		t.Fatalf("Version increment failed: err=%v ver=%d", err, docV2.CurrentVer)
	}

	// Viewer can comment but cannot add editor annotations
	if _, err := mgr.AddComment(ws.ID, "viewer@docverse.local", doc.ID, "comment", 1, "Looks clear"); err != nil {
		t.Fatalf("Viewer comment failed: %v", err)
	}
	if _, err := mgr.AddComment(ws.ID, "viewer@docverse.local", doc.ID, "annotation", 2, "Edit box"); err == nil {
		t.Fatalf("Expected viewer annotation to be rejected")
	}

	// Revoke viewer and verify access fails immediately
	if _, err := mgr.UpdateMember(ws.ID, "owner@docverse.local", "viewer@docverse.local", "", true); err != nil {
		t.Fatalf("Revoke failed: %v", err)
	}
	if _, err := mgr.ListDocs(ws.ID, "viewer@docverse.local"); err == nil {
		t.Fatalf("Expected revoked viewer ListDocs to fail")
	}
}
