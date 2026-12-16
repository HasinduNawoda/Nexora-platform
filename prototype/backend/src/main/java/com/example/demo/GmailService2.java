package com.example.demo;

import com.google.api.client.auth.oauth2.Credential;
import com.google.api.client.extensions.java6.auth.oauth2.AuthorizationCodeInstalledApp;
import com.google.api.client.extensions.jetty.auth.oauth2.LocalServerReceiver;
import com.google.api.client.googleapis.auth.oauth2.GoogleAuthorizationCodeFlow;
import com.google.api.client.googleapis.auth.oauth2.GoogleClientSecrets;
import com.google.api.client.googleapis.javanet.GoogleNetHttpTransport;
import com.google.api.client.http.javanet.NetHttpTransport;
import com.google.api.client.json.JsonFactory;
import com.google.api.client.json.gson.GsonFactory;
import com.google.api.client.util.store.FileDataStoreFactory;
import com.google.api.services.gmail.Gmail;
import com.google.api.services.gmail.GmailScopes;
import com.google.api.services.gmail.model.ListMessagesResponse;
import com.google.api.services.gmail.model.Message;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

@Service
public class GmailService {
    private static final String APPLICATION_NAME = "News Filter Prototype";
    private static final JsonFactory JSON_FACTORY = GsonFactory.getDefaultInstance();
    private static final String TOKENS_DIRECTORY_PATH = "tokens";
    private static final List<String> SCOPES = Collections.singletonList(GmailScopes.GMAIL_READONLY);

    private Gmail getService() throws Exception {
        final NetHttpTransport HTTP_TRANSPORT = GoogleNetHttpTransport.newTrustedTransport();
        InputStream in = GmailService.class.getResourceAsStream("/credentials.json");
        GoogleClientSecrets clientSecrets = GoogleClientSecrets.load(JSON_FACTORY, new InputStreamReader(in));

        GoogleAuthorizationCodeFlow flow = new GoogleAuthorizationCodeFlow.Builder(
                HTTP_TRANSPORT, JSON_FACTORY, clientSecrets, SCOPES)
                .setDataStoreFactory(new FileDataStoreFactory(new java.io.File(TOKENS_DIRECTORY_PATH)))
                .setAccessType("offline")
                .build();

        // OAuth Callback එක සඳහා Port 8888 භාවිතා කරයි
        LocalServerReceiver receiver = new LocalServerReceiver.Builder().setPort(8888).build();
        Credential credential = new AuthorizationCodeInstalledApp(flow, receiver).authorize("user");

        return new Gmail.Builder(HTTP_TRANSPORT, JSON_FACTORY, credential)
                .setApplicationName(APPLICATION_NAME)
                .build();
    }

    public List<String> getNewsEmails(List<String> senders) {
        List<String> emailSnippets = new ArrayList<>();
        try {
            Gmail service = getService();

            // Frontend එකෙන් එවන ලිස්ට් එකෙන් Dynamic Query එක හැදීම
            String query = "";
            if (senders != null && !senders.isEmpty()) {
                query = "from:(" + String.join(" OR ", senders) + ")";
            } else {
                // Senders ලා මුකුත් නැත්නම් default fallback එක
                query = "from:(@openai.com OR @techcrunch.com)";
            }

            ListMessagesResponse response = service.users().messages().list("me").setQ(query).execute();
            // ... (ඉතිරි කේතය කලින් පරිදිමයි)
            List<Message> messages = response.getMessages();

            if (messages != null) {
                for (Message msg : messages) {
                    Message fullMsg = service.users().messages().get("me", msg.getId()).execute();
                    emailSnippets.add(fullMsg.getSnippet()); // ඊමේල් එකේ කෙටි සාරාංශය (Snippet) ලබා ගනී
                }
            } else {
                emailSnippets.add("No news emails found.");
            }
        } catch (Exception e) {
            e.printStackTrace();
            emailSnippets.add("Error fetching emails: " + e.getMessage());
        }
        return emailSnippets;
    }
}