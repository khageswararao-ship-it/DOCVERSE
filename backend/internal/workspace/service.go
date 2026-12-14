package workspace

import (
	"crypto/rand"
	"encoding/hex"
	"encoding/json"
	"errors"
	"net/http"
	"sort"
	"strings"
	"sync"
	"time"

	"docverse/backend/internal/auth"
)

var (
	ErrNotFound  = errors.New("workspace or document not found")
	ErrForbidden = errors.New("insufficient workspace permissions")
)

const (
	RoleOwner  = "owner"
	RoleEditor = "editor"
	RoleViewer = "viewer"
)

type Member struct {
	Email      string `json:"email"`
	Role       string `json:"role"`
	Revoked    bool   `json:"revoked"`
	InviteCode string `json:"invite_code"`
	UpdatedAt  int64  `json:"updated_at"`
}

type DocumentVersion struct {
	Version     int    `json:"version"`
	AuthorEmail string `json:"author_email"`
	Sha256      string `json:"sha256"`
	SizeBytes   int64  `json:"size_bytes"`
	Note        string `json:"note"`
	CreatedAt   int64  `json:"created_at"`
}

type Comment struct {
	ID          string `json:"id"`
	DocID       string `json:"doc_id"`
	AuthorEmail string `json:"author_email"`
	Kind        string `json:"kind"` // comment | annotation
	Page        int    `json:"page"`
	Body        string `json:"body"`
	CreatedAt   int64  `json:"created_at"`
}

type SharedDoc struct {
	ID          string            `json:"id"`
	Title       string            `json:"title"`
	Filename    string            `json:"filename"`
	OwnerEmail  string            `json:"owner_email"`
	CurrentVer  int               `json:"current_version"`
	Versions    []DocumentVersion `json:"versions"`
	Comments    []Comment         `json:"comments"`
	UpdatedAt   int64             `json:"updated_at"`
}

type ActivityEvent struct {
	ID        string `json:"id"`
	Actor     string `json:"actor"`
	Summary   string `json:"summary"`
	CreatedAt int64  `json:"created_at"`
}

type Folder struct {
	ID         string               `json:"id"`
	Name       string               `json:"name"`
	OwnerEmail string               `json:"owner_email"`
	Members    map[string]*Member   `json:"members"`
	Docs       map[string]*SharedDoc `json:"docs"`
	Activity   []ActivityEvent      `json:"activity"`
	CreatedAt  int64                `json:"created_at"`
}

type Manager struct {
	mu         sync.RWMutex
	workspaces map[string]*Folder
	authSvc    *auth.Service
}

func NewManager(authSvc *auth.Service) *Manager {
	return &Manager{
		workspaces: make(map[string]*Folder),
		authSvc:    authSvc,
	}
}

func (m *Manager) RegisterRoutes(mux *http.ServeMux) {
	mux.HandleFunc("POST /v1/workspace", m.handleCreateWorkspace)
	mux.HandleFunc("GET /v1/workspace", m.handleListWorkspaces)
	mux.HandleFunc("POST /v1/workspace/{id}/invite", m.handleInviteMember)
	mux.HandleFunc("PUT /v1/workspace/{id}/member", m.handleUpdateMember)
	mux.HandleFunc("POST /v1/workspace/{id}/docs", m.handleShareDoc)
	mux.HandleFunc("GET /v1/workspace/{id}/docs", m.handleListDocs)
	mux.HandleFunc("POST /v1/workspace/{id}/docs/{docId}/comments", m.handleAddComment)
	mux.HandleFunc("GET /v1/workspace/{id}/activity", m.handleListActivity)
}

func (m *Manager) CreateWorkspace(ownerEmail, name string) (*Folder, error) {
	cleanName := strings.TrimSpace(name)
	cleanEmail := normalizeEmail(ownerEmail)
	if cleanName == "" || cleanEmail == "" {
		return nil, errors.New("workspace name and owner email required")
	}
	now := time.Now().UnixMilli()
	ws := &Folder{
		ID:         "ws_" + randomHex(8),
		Name:       cleanName,
		OwnerEmail: cleanEmail,
		Members: map[string]*Member{
			cleanEmail: {
				Email:      cleanEmail,
				Role:       RoleOwner,
				Revoked:    false,
				InviteCode: "OWNER",
				UpdatedAt:  now,
			},
		},
		Docs:      make(map[string]*SharedDoc),
		Activity:  []ActivityEvent{{ID: "act_" + randomHex(6), Actor: cleanEmail, Summary: "Created shared folder \"" + cleanName + "\"", CreatedAt: now}},
		CreatedAt: now,
	}
	m.mu.Lock()
	m.workspaces[ws.ID] = ws
	m.mu.Unlock()
	return ws, nil
}

func (m *Manager) ListForUser(email string) []*Folder {
	norm := normalizeEmail(email)
	m.mu.RLock()
	defer m.mu.RUnlock()
	var out []*Folder
	for _, ws := range m.workspaces {
		if mem, ok := ws.Members[norm]; ok && !mem.Revoked {
			out = append(out, ws)
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i].CreatedAt > out[j].CreatedAt })
	return out
}

func (m *Manager) InviteMember(wsID, actorEmail, targetEmail, role string) (*Member, error) {
	normActor := normalizeEmail(actorEmail)
	normTarget := normalizeEmail(targetEmail)
	if normTarget == "" {
		return nil, errors.New("valid member email required")
	}
	normRole := normalizeRole(role)
	if normRole == RoleOwner {
		normRole = RoleEditor
	}

	m.mu.Lock()
	defer m.mu.Unlock()
	ws, ok := m.workspaces[wsID]
	if !ok {
		return nil, ErrNotFound
	}
	if !hasRole(ws, normActor, RoleOwner) {
		return nil, ErrForbidden
	}
	now := time.Now().UnixMilli()
	mem := &Member{
		Email:      normTarget,
		Role:       normRole,
		Revoked:    false,
		InviteCode: "DOCVERSE-WS-" + strings.ToUpper(randomHex(4)),
		UpdatedAt:  now,
	}
	ws.Members[normTarget] = mem
	appendActivity(ws, normActor, "Invited "+normTarget+" as "+normRole, now)
	return mem, nil
}

func (m *Manager) UpdateMember(wsID, actorEmail, targetEmail, role string, revoke bool) (*Member, error) {
	normActor := normalizeEmail(actorEmail)
	normTarget := normalizeEmail(targetEmail)

	m.mu.Lock()
	defer m.mu.Unlock()
	ws, ok := m.workspaces[wsID]
	if !ok {
		return nil, ErrNotFound
	}
	if !hasRole(ws, normActor, RoleOwner) {
		return nil, ErrForbidden
	}
	if normTarget == ws.OwnerEmail {
		return nil, errors.New("cannot modify or revoke workspace owner")
	}
	mem, exists := ws.Members[normTarget]
	if !exists {
		return nil, ErrNotFound
	}
	now := time.Now().UnixMilli()
	mem.Revoked = revoke
	if !revoke && role != "" {
		mem.Role = normalizeRole(role)
	}
	mem.UpdatedAt = now
	if revoke {
		appendActivity(ws, normActor, "Revoked access for "+normTarget, now)
	} else {
		appendActivity(ws, normActor, "Updated "+normTarget+" role to "+mem.Role, now)
	}
	return mem, nil
}

func (m *Manager) ShareDocument(wsID, actorEmail, docID, title, filename, sha256Hex string, sizeBytes int64, note string) (*SharedDoc, error) {
	normActor := normalizeEmail(actorEmail)
	m.mu.Lock()
	defer m.mu.Unlock()

	ws, ok := m.workspaces[wsID]
	if !ok {
		return nil, ErrNotFound
	}
	if !hasRole(ws, normActor, RoleEditor) {
		return nil, ErrForbidden
	}
	now := time.Now().UnixMilli()
	if docID == "" {
		docID = "wdoc_" + randomHex(6)
	}

	existing, exists := ws.Docs[docID]
	if !exists {
		doc := &SharedDoc{
			ID:         docID,
			Title:      strings.TrimSpace(title),
			Filename:   strings.TrimSpace(filename),
			OwnerEmail: normActor,
			CurrentVer: 1,
			Versions: []DocumentVersion{{
				Version:     1,
				AuthorEmail: normActor,
				Sha256:      sha256Hex,
				SizeBytes:   sizeBytes,
				Note:        fallback(note, "Initial shared version"),
				CreatedAt:   now,
			}},
			Comments:  []Comment{},
			UpdatedAt: now,
		}
		ws.Docs[docID] = doc
		appendActivity(ws, normActor, "Shared \""+doc.Filename+"\" (v1)", now)
		return doc, nil
	}

	nextVer := existing.CurrentVer + 1
	existing.CurrentVer = nextVer
	existing.UpdatedAt = now
	existing.Versions = append(existing.Versions, DocumentVersion{
		Version:     nextVer,
		AuthorEmail: normActor,
		Sha256:      sha256Hex,
		SizeBytes:   sizeBytes,
		Note:        fallback(note, "Updated document version"),
		CreatedAt:   now,
	})
	appendActivity(ws, normActor, "Uploaded "+existing.Filename+" v"+itoa(nextVer), now)
	return existing, nil
}

func (m *Manager) AddComment(wsID, actorEmail, docID, kind string, page int, body string) (*Comment, error) {
	normActor := normalizeEmail(actorEmail)
	cleanBody := strings.TrimSpace(body)
	if cleanBody == "" {
		return nil, errors.New("comment text required")
	}

	m.mu.Lock()
	defer m.mu.Unlock()
	ws, ok := m.workspaces[wsID]
	if !ok {
		return nil, ErrNotFound
	}
	if !hasRole(ws, normActor, RoleViewer) {
		return nil, ErrForbidden
	}
	doc, ok := ws.Docs[docID]
	if !ok {
		return nil, ErrNotFound
	}
	k := strings.ToLower(strings.TrimSpace(kind))
	if k != "annotation" {
		k = "comment"
	} else if !hasRole(ws, normActor, RoleEditor) {
		return nil, ErrForbidden
	}
	if page < 1 {
		page = 1
	}
	now := time.Now().UnixMilli()
	c := Comment{
		ID:          "cmt_" + randomHex(6),
		DocID:       docID,
		AuthorEmail: normActor,
		Kind:        k,
		Page:        page,
		Body:        cleanBody,
		CreatedAt:   now,
	}
	doc.Comments = append(doc.Comments, c)
	appendActivity(ws, normActor, "Added "+k+" on "+doc.Filename+" (p."+itoa(page)+")", now)
	return &c, nil
}

func (m *Manager) ListDocs(wsID, actorEmail string) ([]*SharedDoc, error) {
	normActor := normalizeEmail(actorEmail)
	m.mu.RLock()
	defer m.mu.RUnlock()
	ws, ok := m.workspaces[wsID]
	if !ok {
		return nil, ErrNotFound
	}
	if !hasRole(ws, normActor, RoleViewer) {
		return nil, ErrForbidden
	}
	out := make([]*SharedDoc, 0, len(ws.Docs))
	for _, d := range ws.Docs {
		out = append(out, d)
	}
	sort.Slice(out, func(i, j int) bool { return out[i].UpdatedAt > out[j].UpdatedAt })
	return out, nil
}

func (m *Manager) ListActivity(wsID, actorEmail string) ([]ActivityEvent, error) {
	normActor := normalizeEmail(actorEmail)
	m.mu.RLock()
	defer m.mu.RUnlock()
	ws, ok := m.workspaces[wsID]
	if !ok {
		return nil, ErrNotFound
	}
	if !hasRole(ws, normActor, RoleViewer) {
		return nil, ErrForbidden
	}
	out := make([]ActivityEvent, len(ws.Activity))
	copy(out, ws.Activity)
	return out, nil
}

// HTTP handlers

func (m *Manager) authenticateEmail(w http.ResponseWriter, r *http.Request) (string, bool) {
	userID, _, err := m.authSvc.Authenticate(auth.ExtractBearer(r))
	if err != nil {
		writeErr(w, http.StatusUnauthorized, err.Error())
		return "", false
	}
	email := m.authSvc.EmailForUser(userID)
	if email == "" {
		writeErr(w, http.StatusUnauthorized, "account not found")
		return "", false
	}
	return email, true
}

func (m *Manager) handleCreateWorkspace(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	var req struct {
		Name string `json:"name"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	ws, err := m.CreateWorkspace(email, req.Name)
	if err != nil {
		writeErr(w, http.StatusBadRequest, err.Error())
		return
	}
	writeJSON(w, http.StatusCreated, ws)
}

func (m *Manager) handleListWorkspaces(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"workspaces": m.ListForUser(email)})
}

func (m *Manager) handleInviteMember(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	var req struct {
		Email string `json:"email"`
		Role  string `json:"role"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	mem, err := m.InviteMember(r.PathValue("id"), email, req.Email, req.Role)
	if err != nil {
		writeMappedErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, mem)
}

func (m *Manager) handleUpdateMember(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	var req struct {
		Email   string `json:"email"`
		Role    string `json:"role"`
		Revoked bool   `json:"revoked"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	mem, err := m.UpdateMember(r.PathValue("id"), email, req.Email, req.Role, req.Revoked)
	if err != nil {
		writeMappedErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, mem)
}

func (m *Manager) handleShareDoc(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	var req struct {
		DocID     string `json:"doc_id"`
		Title     string `json:"title"`
		Filename  string `json:"filename"`
		Sha256    string `json:"sha256"`
		SizeBytes int64  `json:"size_bytes"`
		Note      string `json:"note"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	doc, err := m.ShareDocument(r.PathValue("id"), email, req.DocID, req.Title, req.Filename, req.Sha256, req.SizeBytes, req.Note)
	if err != nil {
		writeMappedErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, doc)
}

func (m *Manager) handleListDocs(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	docs, err := m.ListDocs(r.PathValue("id"), email)
	if err != nil {
		writeMappedErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"documents": docs})
}

func (m *Manager) handleAddComment(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	var req struct {
		Kind string `json:"kind"`
		Page int    `json:"page"`
		Body string `json:"body"`
	}
	if err := json.NewDecoder(r.Body).Decode(&req); err != nil {
		writeErr(w, http.StatusBadRequest, "invalid json")
		return
	}
	cmt, err := m.AddComment(r.PathValue("id"), email, r.PathValue("docId"), req.Kind, req.Page, req.Body)
	if err != nil {
		writeMappedErr(w, err)
		return
	}
	writeJSON(w, http.StatusCreated, cmt)
}

func (m *Manager) handleListActivity(w http.ResponseWriter, r *http.Request) {
	email, ok := m.authenticateEmail(w, r)
	if !ok {
		return
	}
	acts, err := m.ListActivity(r.PathValue("id"), email)
	if err != nil {
		writeMappedErr(w, err)
		return
	}
	writeJSON(w, http.StatusOK, map[string]any{"activity": acts})
}

func hasRole(ws *Folder, email string, minRole string) bool {
	mem, ok := ws.Members[email]
	if !ok || mem.Revoked {
		return false
	}
	return roleRank(mem.Role) >= roleRank(minRole)
}

func roleRank(role string) int {
	switch strings.ToLower(strings.TrimSpace(role)) {
	case RoleOwner:
		return 3
	case RoleEditor:
		return 2
	case RoleViewer:
		return 1
	default:
		return 0
	}
}

func normalizeRole(role string) string {
	switch strings.ToLower(strings.TrimSpace(role)) {
	case RoleOwner:
		return RoleOwner
	case RoleEditor:
		return RoleEditor
	default:
		return RoleViewer
	}
}

func normalizeEmail(e string) string {
	return strings.ToLower(strings.TrimSpace(e))
}

func appendActivity(ws *Folder, actor, summary string, now int64) {
	ws.Activity = append([]ActivityEvent{{
		ID:        "act_" + randomHex(6),
		Actor:     actor,
		Summary:   summary,
		CreatedAt: now,
	}}, ws.Activity...)
}

func randomHex(nBytes int) string {
	b := make([]byte, nBytes)
	_, _ = rand.Read(b)
	return hex.EncodeToString(b)
}

func fallback(s, d string) string {
	if strings.TrimSpace(s) == "" {
		return d
	}
	return strings.TrimSpace(s)
}

func itoa(n int) string {
	if n == 0 {
		return "0"
	}
	sign := ""
	if n < 0 {
		sign = "-"
		n = -n
	}
	var buf [20]byte
	i := len(buf)
	for n > 0 {
		i--
		buf[i] = byte('0' + n%10)
		n /= 10
	}
	return sign + string(buf[i:])
}

func writeMappedErr(w http.ResponseWriter, err error) {
	switch {
	case errors.Is(err, ErrForbidden):
		writeErr(w, http.StatusForbidden, err.Error())
	case errors.Is(err, ErrNotFound):
		writeErr(w, http.StatusNotFound, err.Error())
	default:
		writeErr(w, http.StatusBadRequest, err.Error())
	}
}

func writeErr(w http.ResponseWriter, code int, msg string) {
	writeJSON(w, code, map[string]string{"error": msg})
}

func writeJSON(w http.ResponseWriter, code int, body any) {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(code)
	_ = json.NewEncoder(w).Encode(body)
}
