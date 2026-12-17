import type {
  ArticleComment,
  BookmarksPage,
  CommentsPage,
  InteractionType,
  MediaFormat,
  ReadingDepth,
  ReadingHistoryPage,
  RecommendationsResponse,
  TechnicalLevel,
  UserArticleState,
  UserPreferences,
  UserProfile,
} from "../types";
import { api } from "./api";

export interface SavePreferencesPayload {
  categoryIds: number[];
  preferredDepth: ReadingDepth;
  preferredTechLevel: TechnicalLevel;
  preferredMediaFormat: MediaFormat;
  onboardingCompleted: boolean;
}

export interface RecordEventPayload {
  articleId: number;
  eventType: InteractionType;
  dwellSeconds?: number;
  scrollPercent?: number;
}

export function fetchUserPreferences(): Promise<UserPreferences> {
  return api.get<UserPreferences>("/user/preferences");
}

export function saveUserPreferences(payload: SavePreferencesPayload): Promise<UserPreferences> {
  return api.put<UserPreferences>("/user/preferences", payload);
}

export function fetchUserArticleState(articleId: number): Promise<UserArticleState> {
  return api.get<UserArticleState>(`/user/articles/${articleId}/state`);
}

export function recordUserEvent(payload: RecordEventPayload): Promise<UserArticleState> {
  return api.post<UserArticleState>("/user/events", payload);
}

export function recordUserEventBatch(events: RecordEventPayload[]): Promise<{ recorded: number }> {
  return api.post<{ recorded: number }>("/user/events/batch", { events });
}

export function fetchBookmarks(page = 0, size = 20): Promise<BookmarksPage> {
  return api.get<BookmarksPage>(`/user/bookmarks?page=${page}&size=${size}`);
}

export function fetchRecommendations(limit = 12): Promise<RecommendationsResponse> {
  return api.get<RecommendationsResponse>(`/recommendations?limit=${limit}`);
}

export function fetchArticleComments(slug: string, page = 0, size = 20): Promise<CommentsPage> {
  return api.get<CommentsPage>(`/articles/${encodeURIComponent(slug)}/comments?page=${page}&size=${size}`);
}

export function postArticleComment(slug: string, body: string): Promise<ArticleComment> {
  return api.post<ArticleComment>(`/articles/${encodeURIComponent(slug)}/comments`, { body });
}

export function deleteArticleComment(slug: string, commentId: number): Promise<{ commentCount: number }> {
  return api.delete<{ commentCount: number }>(`/articles/${encodeURIComponent(slug)}/comments/${commentId}`);
}

export function fetchUserProfile(): Promise<UserProfile> {
  return api.get<UserProfile>("/user/profile");
}

export function updateUserProfile(payload: { email?: string; removeAvatar?: boolean }): Promise<UserProfile> {
  return api.put<UserProfile>("/user/profile", payload);
}

export async function uploadUserAvatar(file: File): Promise<UserProfile> {
  return api.upload("/user/profile/avatar", file) as unknown as Promise<UserProfile>;
}

export function resetUserAvatar(): Promise<UserProfile> {
  return api.delete<UserProfile>("/user/profile/avatar");
}

export function fetchReadingHistory(page = 0, size = 20): Promise<ReadingHistoryPage> {
  return api.get<ReadingHistoryPage>(`/user/history?page=${page}&size=${size}`);
}
