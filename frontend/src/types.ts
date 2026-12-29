// Mirrors the backend's Article / Category entities (see README — Spring Boot
// + PostgreSQL). Keep this in sync with the API's DTO shape so the response
// from /api/articles can be passed straight into these components.
//
// This is the ONLY types file in the project — src/types.ts (a duplicate,
// conflicting definition previously used only by the admin pages) has been
// removed. Both "../types" and "../../types" imports now resolve here.

export type ArticleStatus = "DRAFT" | "PUBLISHED";

// Rich content is modeled as an ordered list of typed blocks rather than a
// single content string. This is what lets the editor interleave headings,
// paragraphs, images, video (uploaded or YouTube), and audio in any order
// the author writes them in. The backend's Article.content column (see
// SECURITY/DATABASE notes in the project brief) stores exactly this shape
// as JSON, so this stays a drop-in match for the future API response.
export interface HeadingBlock {
  id: string;
  type: "heading";
  text: string;
}

export interface ParagraphBlock {
  id: string;
  type: "paragraph";
  text: string;
}

export interface ImageBlock {
  id: string;
  type: "image";
  /** Data URL (local upload) or remote URL. */
  url: string;
  caption?: string;
}

export interface VideoBlock {
  id: string;
  type: "video";
  source: "upload" | "youtube";
  /** Object/data URL for an upload, or a normalized YouTube embed URL. */
  url: string;
  caption?: string;
}

export interface AudioBlock {
  id: string;
  type: "audio";
  url: string;
  caption?: string;
}

export type ContentBlock = HeadingBlock | ParagraphBlock | ImageBlock | VideoBlock | AudioBlock;

export interface Article {
  id: number;
  /** Zero-padded display index, e.g. "01". Cosmetic only — not a DB field. */
  index: string;
  /** Display names of the article's categories. Any admin-created category name is valid here, not just the 5 starter ones. Empty array = Uncategorized. */
  categories: string[];
  /** Backend Category.id list — needed when saving, since the API links articles to categories by id, not by name. */
  categoryIds: number[];
  title: string;
  /** URL slug, e.g. "gpt-5-6-explained" → /articles/gpt-5-6-explained */
  slug?: string;
  excerpt: string;
  /** Full body, as an ordered list of rich content blocks. */
  content: ContentBlock[];
  author?: string;
  /** ISO date string from the backend; formatted for display in the UI layer. */
  date: string;
  readTime: string;
  views: string;
  commentCount?: number;
  featured?: boolean;
  status?: ArticleStatus;
  imagePath?: string;
  metaTitle?: string;
  metaDescription?: string;
}

// The list of categories shown in nav/filters is no longer fixed — it's
// fetched live from the backend via useCategories() (see lib/categories.ts),
// plus the two built-in pseudo-categories "All" and "Uncategorized".
export type CategoryFilter = string;

// Admin: category management. Deliberately typed with a plain `name: string`
// rather than a fixed union — the whole point of the category manager is
// letting an admin create categories beyond the original starter set.
export interface CategoryItem {
  id: number;
  name: string;
  articleCount: number;
}

export interface AdminUser {
  username: string;
  token: string;
}

export type ChatSourceType = "CURRENT_ARTICLE" | "NEXORA_ARTICLE" | "WEB";

export interface ChatSource {
  type: ChatSourceType;
  title: string;
  url: string;
}

export interface ChatHistoryItem {
  role: "user" | "assistant";
  text: string;
}

export interface ChatRequest {
  message: string;
  articleSlug?: string;
  highlightedText?: string;
  history: ChatHistoryItem[];
}

export interface ChatResponse {
  reply: string;
  sources: ChatSource[];
}

export interface ChatMessage {
  id: string;
  role: "user" | "assistant";
  text: string;
  highlightedText?: string;
  sources?: ChatSource[];
  isError?: boolean;
}


export type UserRole = "ADMIN" | "USER";

export interface AuthSession {
  username: string;
  role: UserRole;
  email?: string | null;
  avatarUrl?: string | null;
  newsletterSubscribed?: boolean;
}

export type ReadingDepth = "ANY" | "QUICK_BRIEF" | "STANDARD" | "DEEP_DIVE";
export type TechnicalLevel = "ANY" | "FOUNDATIONAL" | "PRACTITIONER" | "DEEP_RESEARCH";
export type MediaFormat = "BALANCED" | "TEXT_FOCUSED" | "VIDEO_HEAVY" | "AUDIO_FRIENDLY";

export interface UserPreferences {
  categoryIds: number[];
  categoryNames: string[];
  preferredDepth: ReadingDepth;
  preferredTechLevel: TechnicalLevel;
  preferredMediaFormat: MediaFormat;
  onboardingCompleted: boolean;
  updatedAt?: string | null;
}

export type InteractionType =
  | "IMPRESSION"
  | "CLICK"
  | "READ_COMPLETE"
  | "BOOKMARK"
  | "UNBOOKMARK"
  | "LIKE"
  | "UNLIKE"
  | "DISMISS"
  | "ASK_EMA"
  | "COMMENT";

export interface UserArticleState {
  articleId: number;
  bookmarked: boolean;
  liked: boolean;
  dismissed: boolean;
  completed: boolean;
}

export interface BookmarkedArticle {
  id: number;
  title: string;
  slug: string;
  excerpt: string;
  author?: string;
  date?: string;
  readTime?: string;
  views: number;
  commentCount?: number;
  imagePath?: string | null;
  categories: string[];
  bookmarkedAt?: string | null;
}

export interface BookmarksPage {
  items: BookmarkedArticle[];
  page: number;
  totalPages: number;
  totalElements: number;
}


export interface RecommendedArticle {
  id: number;
  title: string;
  slug: string;
  excerpt: string;
  author?: string | null;
  date?: string | null;
  readTime?: string | null;
  views: number;
  commentCount?: number;
  imagePath?: string | null;
  categories: string[];
  score: number;
  reasons: string[];
  readingDepth: ReadingDepth | string;
  technicalLevel: TechnicalLevel | string;
  mediaFormat: MediaFormat | string;
}

export interface RecommendationsResponse {
  items: RecommendedArticle[];
  modelVersion: string;
  fallbackUsed: boolean;
  onboardingCompleted: boolean;
}


export interface ArticleComment {
  id: number;
  parentId?: number | null;
  replyToUsername?: string | null;
  authorUsername: string;
  authorRole: UserRole | string;
  body: string;
  createdAt: string;
  canDelete: boolean;
  replies?: ArticleComment[];
}

export interface CommentsPage {
  items: ArticleComment[];
  page: number;
  totalPages: number;
  totalElements: number;
  totalComments?: number;
}

export interface UserProfile {
  username: string;
  email?: string | null;
  avatarUrl?: string | null;
  createdAt?: string | null;
}

export interface ReadingHistoryItem {
  id: number;
  title: string;
  slug: string;
  excerpt: string;
  author?: string | null;
  date?: string | null;
  readTime?: string | null;
  views: number;
  commentCount?: number;
  imagePath?: string | null;
  categories: string[];
  lastEventType?: string | null;
  completed: boolean;
  scrollPercent?: number | null;
  dwellSeconds?: number | null;
  lastInteractedAt?: string | null;
}

export interface ReadingHistoryPage {
  items: ReadingHistoryItem[];
  page: number;
  totalPages: number;
  totalElements: number;
}

export interface LikedArticle {
  id: number;
  title: string;
  slug: string;
  excerpt: string;
  author?: string | null;
  date?: string | null;
  readTime?: string | null;
  views: number;
  commentCount?: number;
  imagePath?: string | null;
  categories: string[];
  likedAt?: string | null;
}

export interface UserLikesPage {
  items: LikedArticle[];
  page: number;
  totalPages: number;
  totalElements: number;
}

export interface UserCommentActivity {
  id: number;
  articleId: number;
  articleTitle: string;
  articleSlug: string;
  body: string;
  createdAt: string;
}

export interface UserCommentsPage {
  items: UserCommentActivity[];
  page: number;
  totalPages: number;
  totalElements: number;
}

export type ReadingFontSize = "COMPACT" | "STANDARD" | "LARGE";

export interface FeedSettings {
  emaWidgetEnabled: boolean;
  highlightAskEnabled: boolean;
  readingFontSize: ReadingFontSize;
  dismissedCount: number;
}

export interface NewsletterUserStatus {
  subscribed: boolean;
  email?: string | null;
  hasEmail: boolean;
}

export interface DigestArticleItem {
  id: number;
  title: string;
  slug: string;
  excerpt: string;
  imagePath?: string | null;
  date?: string | null;
  alreadySent: boolean;
}

export interface NewsletterSettings {
  autoSendEnabled: boolean;
  autoSendHour: number;
  autoSendMinute: number;
  autoSendTimezone: string;
  autoBaselineDate: string;
  lastAutoAttemptDate?: string | null;
}

export interface NewsletterCampaign {
  id: number;
  subject: string;
  mode: string;
  articleCount: number;
  recipientCount: number;
  sentCount: number;
  failedCount: number;
  status: string;
  errorSummary?: string | null;
  sentAt?: string | null;
}

export interface NewsletterDashboard {
  gmailConnected: boolean;
  gmailEmail?: string | null;
  activeSubscribers: number;
  settings: NewsletterSettings;
  queuedArticles: DigestArticleItem[];
  recentPublishedArticles: DigestArticleItem[];
  campaigns: NewsletterCampaign[];
  defaultSubject: string;
}

export interface NewsletterSubscriberItem {
  id: number;
  email: string;
  subscribed: boolean;
  source: string;
  readerUsername?: string | null;
  subscribedAt?: string | null;
  unsubscribedAt?: string | null;
  createdAt?: string | null;
}

export interface NewsletterSubscribersPage {
  items: NewsletterSubscriberItem[];
  page: number;
  totalPages: number;
  totalElements: number;
  activeCount: number;
}
