package main

import (
	"bytes"
	"encoding/json"
	"io"
	"log"
	"net/http"
	"os"
	"strings"
	"time"
)

type chatRequest struct {
	Message string `json:"message"`
	History []struct {
		Role    string `json:"role"`
		Content string `json:"content"`
	} `json:"history"`
}

type providerRequest struct {
	Model    string              `json:"model"`
	Messages []map[string]string `json:"messages"`
}

type providerResponse struct {
	Choices []struct {
		Message struct {
			Content string `json:"content"`
		} `json:"message"`
	} `json:"choices"`
}

func main() {
	mux := http.NewServeMux()
	mux.HandleFunc("GET /health", func(w http.ResponseWriter, r *http.Request) {
		writeJSON(w, http.StatusOK, map[string]any{"ok": true, "service": "Haedar AI"})
	})
	mux.HandleFunc("POST /v1/chat", chatHandler)

	port := env("PORT", "8080")
	srv := &http.Server{
		Addr:              ":" + port,
		Handler:           cors(mux),
		ReadHeaderTimeout: 5 * time.Second,
		ReadTimeout:       20 * time.Second,
		WriteTimeout:      90 * time.Second,
	}
	log.Printf("Haedar AI server listening on :%s", port)
	log.Fatal(srv.ListenAndServe())
}

func chatHandler(w http.ResponseWriter, r *http.Request) {
	if r.Header.Get("Content-Type") != "" && !strings.Contains(r.Header.Get("Content-Type"), "application/json") {
		writeError(w, http.StatusUnsupportedMediaType, "Content-Type must be application/json")
		return
	}
	r.Body = http.MaxBytesReader(w, r.Body, 1<<20)
	var input chatRequest
	if err := json.NewDecoder(r.Body).Decode(&input); err != nil {
		writeError(w, http.StatusBadRequest, "Invalid JSON request")
		return
	}
	input.Message = strings.TrimSpace(input.Message)
	if input.Message == "" {
		writeError(w, http.StatusBadRequest, "message is required")
		return
	}

	baseURL := strings.TrimRight(os.Getenv("AI_BASE_URL"), "/")
	apiKey := os.Getenv("AI_API_KEY")
	model := os.Getenv("AI_MODEL")
	if baseURL == "" || apiKey == "" || model == "" {
		writeError(w, http.StatusServiceUnavailable, "AI provider is not configured")
		return
	}

	messages := []map[string]string{
		{"role": "system", "content": "You are Haedar AI, a concise multilingual voice assistant. Reply in the user's language. For device actions, explain the requested action clearly; the Android app executes only supported local actions."},
	}
	for _, item := range input.History {
		if (item.Role == "user" || item.Role == "assistant") && strings.TrimSpace(item.Content) != "" {
			messages = append(messages, map[string]string{"role": item.Role, "content": item.Content})
		}
	}
	messages = append(messages, map[string]string{"role": "user", "content": input.Message})

	payload, _ := json.Marshal(providerRequest{Model: model, Messages: messages})
	req, err := http.NewRequestWithContext(r.Context(), http.MethodPost, baseURL+"/chat/completions", bytes.NewReader(payload))
	if err != nil {
		writeError(w, http.StatusInternalServerError, "Could not create provider request")
		return
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Authorization", "Bearer "+apiKey)

	client := &http.Client{Timeout: 75 * time.Second}
	resp, err := client.Do(req)
	if err != nil {
		writeError(w, http.StatusBadGateway, "AI provider connection failed")
		return
	}
	defer resp.Body.Close()
	body, err := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	if err != nil {
		writeError(w, http.StatusBadGateway, "Could not read AI provider response")
		return
	}
	if resp.StatusCode < 200 || resp.StatusCode >= 300 {
		log.Printf("AI provider returned status %d", resp.StatusCode)
		writeError(w, http.StatusBadGateway, "AI provider returned an error")
		return
	}

	var result providerResponse
	if err := json.Unmarshal(body, &result); err != nil || len(result.Choices) == 0 {
		writeError(w, http.StatusBadGateway, "Unsupported AI provider response format")
		return
	}
	answer := strings.TrimSpace(result.Choices[0].Message.Content)
	if answer == "" {
		writeError(w, http.StatusBadGateway, "AI provider returned an empty response")
		return
	}
	writeJSON(w, http.StatusOK, map[string]string{"reply": answer})
}

func env(key, fallback string) string {
	if value := strings.TrimSpace(os.Getenv(key)); value != "" {
		return value
	}
	return fallback
}

func writeJSON(w http.ResponseWriter, status int, value any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	w.WriteHeader(status)
	_ = json.NewEncoder(w).Encode(value)
}

func writeError(w http.ResponseWriter, status int, message string) {
	writeJSON(w, status, map[string]string{"error": message})
}

func cors(next http.Handler) http.Handler {
	return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Access-Control-Allow-Origin", "*")
		w.Header().Set("Access-Control-Allow-Headers", "Content-Type, Authorization")
		w.Header().Set("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
		if r.Method == http.MethodOptions {
			w.WriteHeader(http.StatusNoContent)
			return
		}
		next.ServeHTTP(w, r)
	})
}

