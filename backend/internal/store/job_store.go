package store

import (
	"context"
	"sort"
	"sync"

	"github.com/instaflow/backend/internal/domain"
)

type JobStore struct {
	mu      sync.RWMutex
	jobs    map[string]*domain.DownloadJob
	cancels map[string]context.CancelFunc
	maxKeep int
}

func NewJobStore(maxKeep int) *JobStore {
	if maxKeep <= 0 {
		maxKeep = 200
	}
	return &JobStore{
		jobs:    make(map[string]*domain.DownloadJob),
		cancels: make(map[string]context.CancelFunc),
		maxKeep: maxKeep,
	}
}

func (s *JobStore) Create(job *domain.DownloadJob, cancel context.CancelFunc) {
	s.mu.Lock()
	defer s.mu.Unlock()
	clone := *job
	s.jobs[job.ID] = &clone
	if cancel != nil {
		s.cancels[job.ID] = cancel
	}
	s.pruneLocked()
}

func (s *JobStore) Get(id string) (*domain.DownloadJob, bool) {
	s.mu.RLock()
	defer s.mu.RUnlock()
	j, ok := s.jobs[id]
	if !ok {
		return nil, false
	}
	clone := *j
	return &clone, true
}

func (s *JobStore) Update(id string, fn func(*domain.DownloadJob)) (*domain.DownloadJob, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	j, ok := s.jobs[id]
	if !ok {
		return nil, false
	}
	fn(j)
	clone := *j
	return &clone, true
}

func (s *JobStore) UpdateIfAttempt(id string, attempt int, fn func(*domain.DownloadJob)) (*domain.DownloadJob, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	j, ok := s.jobs[id]
	if !ok || j.Attempt != attempt {
		return nil, false
	}
	fn(j)
	clone := *j
	return &clone, true
}

func (s *JobStore) RetryIfEligible(id string, cancel context.CancelFunc, fn func(*domain.DownloadJob)) (*domain.DownloadJob, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	j, ok := s.jobs[id]
	if !ok {
		return nil, false
	}
	if j.Status != domain.JobStatusFailed && j.Status != domain.JobStatusCancelled {
		return nil, false
	}
	fn(j)
	if cancel != nil {
		s.cancels[id] = cancel
	}
	clone := *j
	return &clone, true
}

func (s *JobStore) IsCurrentAttempt(id string, attempt int) bool {
	s.mu.RLock()
	defer s.mu.RUnlock()
	j, ok := s.jobs[id]
	return ok && j.Attempt == attempt
}

func (s *JobStore) SetCancel(id string, cancel context.CancelFunc) {
	s.mu.Lock()
	defer s.mu.Unlock()
	if cancel == nil {
		delete(s.cancels, id)
		return
	}
	s.cancels[id] = cancel
}

func (s *JobStore) ClearCancelIfAttempt(id string, attempt int) {
	s.mu.Lock()
	defer s.mu.Unlock()
	j, ok := s.jobs[id]
	if !ok || j.Attempt != attempt {
		return
	}
	delete(s.cancels, id)
}

func (s *JobStore) Cancel(id string) bool {
	s.mu.Lock()
	cancel, ok := s.cancels[id]
	if ok {
		delete(s.cancels, id)
	}
	s.mu.Unlock()
	if ok && cancel != nil {
		cancel()
		return true
	}
	return false
}

func (s *JobStore) List() []*domain.DownloadJob {
	s.mu.RLock()
	defer s.mu.RUnlock()
	items := make([]*domain.DownloadJob, 0, len(s.jobs))
	for _, j := range s.jobs {
		clone := *j
		items = append(items, &clone)
	}
	sort.Slice(items, func(i, j int) bool {
		return items[i].CreatedAt.After(items[j].CreatedAt)
	})
	return items
}

func (s *JobStore) Delete(id string) (*domain.DownloadJob, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	j, ok := s.jobs[id]
	if !ok {
		return nil, false
	}
	if cancel, exists := s.cancels[id]; exists {
		cancel()
		delete(s.cancels, id)
	}
	delete(s.jobs, id)
	clone := *j
	return &clone, true
}

func (s *JobStore) Clear() []*domain.DownloadJob {
	s.mu.Lock()
	defer s.mu.Unlock()
	removed := make([]*domain.DownloadJob, 0, len(s.jobs))
	for id, cancel := range s.cancels {
		if cancel != nil {
			cancel()
		}
		delete(s.cancels, id)
	}
	for id, j := range s.jobs {
		clone := *j
		removed = append(removed, &clone)
		delete(s.jobs, id)
	}
	return removed
}

func (s *JobStore) ActiveCount() int {
	s.mu.RLock()
	defer s.mu.RUnlock()
	count := 0
	for _, j := range s.jobs {
		if j.Status == domain.JobStatusQueued || j.Status == domain.JobStatusFetching || j.Status == domain.JobStatusProcessing {
			count++
		}
	}
	return count
}

func (s *JobStore) pruneLocked() {
	if len(s.jobs) <= s.maxKeep {
		return
	}
	items := make([]*domain.DownloadJob, 0, len(s.jobs))
	for _, j := range s.jobs {
		items = append(items, j)
	}
	sort.Slice(items, func(i, j int) bool {
		return items[i].CreatedAt.Before(items[j].CreatedAt)
	})
	excess := len(s.jobs) - s.maxKeep
	for _, j := range items {
		if excess <= 0 {
			break
		}
		if j.Status == domain.JobStatusCompleted || j.Status == domain.JobStatusFailed || j.Status == domain.JobStatusCancelled {
			delete(s.jobs, j.ID)
			excess--
		}
	}
}
