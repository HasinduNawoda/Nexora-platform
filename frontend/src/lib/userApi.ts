import type {
  ArticleComment,
  BookmarksPage,
  CommentsPage,
  FeedSettings,
  InteractionType,
  MediaFormat,
  ReadingDepth,
  ReadingFontSize,
  ReadingHistoryPage,
  RecommendationsResponse,
  TechnicalLevel,
  UserArticleState,
  UserCommentsPage,
  UserLikesPage,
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

export function postArticleComment(slug: string, body: string, parentId?: number): Promise<ArticleComment> {
  return api.post<ArticleComment>(`/articles/${encodeURIComponent(slug)}/comments`, {
    body,
    ...(parentId !== undefined ? { parentId } : {}),
  });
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

export function changeUserPassword(payload: {
  currentPassword: string;
  newPassword: string;
}): Promise<{ message: string; token?: string }> {
  return api.post<{ message: string; token?: string }>("/user/profile/password", payload);
}

export function fetchReadingHistory(page = 0, size = 20): Promise<ReadingHistoryPage> {
  return api.get<ReadingHistoryPage>(`/user/history?page=${page}&size=${size}`);
}

export function fetchLikedArticles(page = 0, size = 20): Promise<UserLikesPage> {
  return api.get<UserLikesPage>(`/user/likes?page=${page}&size=${size}`);
}

export function fetchUserComments(page = 0, size = 20): Promise<UserCommentsPage> {
  return api.get<UserCommentsPage>(`/user/comments?page=${page}&size=${size}`);
}

export function fetchFeedSettings(): Promise<FeedSettings> {
  return api.get<FeedSettings>("/user/feed-settings");
}

export function updateFeedSettings(payload: {
  emaWidgetEnabled: boolean;
  highlightAskEnabled: boolean;
  readingFontSize: ReadingFontSize;
}): Promise<FeedSettings> {
  return api.put<FeedSettings>("/user/feed-settings", payload);
}

export function resetDismissedStories(): Promise<{ cleared: number }> {
  return api.post<{ cleared: number }>("/user/feed/reset-dismissed");
}

export function deleteUserAccount(password: string): Promise<{ message: string }> {
  return api.post<{ message: string }>("/user/profile/delete", { password });
}
