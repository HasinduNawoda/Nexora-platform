import { api } from "./api";
import type {
  NewsletterCampaign,
  NewsletterDashboard,
  NewsletterSettings,
  NewsletterSubscribersPage,
  NewsletterUserStatus,
} from "../types";

export async function subscribeToNewsletter(email: string, website = ""): Promise<{ message: string }> {
  return api.post<{ message: string }>("/newsletter/subscribe", {
    email: email.trim(),
    website,
  });
}

export async function unsubscribeFromNewsletter(token: string): Promise<{ message: string }> {
  return api.post<{ message: string }>("/newsletter/unsubscribe", {
    token: token.trim(),
  });
}

export async function fetchUserNewsletterStatus(): Promise<NewsletterUserStatus> {
  return api.get<NewsletterUserStatus>("/user/newsletter");
}

export async function updateUserNewsletterPreference(
  subscribed: boolean
): Promise<NewsletterUserStatus> {
  return api.put<NewsletterUserStatus>("/user/newsletter", { subscribed });
}

export async function fetchAdminNewsletterDashboard(): Promise<NewsletterDashboard> {
  return api.get<NewsletterDashboard>("/admin/newsletter");
}

export async function previewAdminNewsletterDigest(payload: {
  articleIds: number[];
  leadSummary: string;
  subject: string;
}): Promise<{ subject: string; htmlBody: string }> {
  return api.post<{ subject: string; htmlBody: string }>("/admin/newsletter/preview", payload);
}

export async function updateAdminNewsletterSettings(payload: {
  autoSendEnabled: boolean;
  autoSendHour: number;
  autoSendMinute: number;
  autoSendTimezone: string;
}): Promise<NewsletterSettings> {
  return api.put<NewsletterSettings>("/admin/newsletter/settings", payload);
}

export async function sendAdminNewsletterDigest(payload: {
  articleIds: number[];
  leadSummary: string;
  subject: string;
}): Promise<NewsletterCampaign> {
  return api.post<NewsletterCampaign>("/admin/newsletter/send", payload);
}

export async function fetchAdminNewsletterSubscribers(params: {
  page?: number;
  size?: number;
  q?: string;
}): Promise<NewsletterSubscribersPage> {
  const qs = new URLSearchParams({
    page: String(params.page ?? 0),
    size: String(params.size ?? 20),
  });
  if (params.q && params.q.trim()) {
    qs.set("q", params.q.trim());
  }
  return api.get<NewsletterSubscribersPage>(`/admin/newsletter/subscribers?${qs.toString()}`);
}

export async function deleteAdminNewsletterSubscriber(id: number): Promise<void> {
  return api.delete(`/admin/newsletter/subscribers/${id}`);
}
