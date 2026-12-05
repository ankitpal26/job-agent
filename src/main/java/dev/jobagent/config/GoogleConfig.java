package dev.jobagent.config;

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
import com.google.api.services.sheets.v4.Sheets;
import com.google.api.services.sheets.v4.SheetsScopes;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.File;
import java.io.FileReader;
import java.util.List;

/**
 * One OAuth consent covers Gmail (drafts, send, read threads) and Sheets.
 * First run opens a browser on localhost:8888 for consent; the token is cached in tokens-dir.
 */
@Configuration
public class GoogleConfig {

    private static final String APP_NAME = "job-agent";
    private static final JsonFactory JSON = GsonFactory.getDefaultInstance();
    private static final List<String> SCOPES = List.of(GmailScopes.GMAIL_MODIFY, SheetsScopes.SPREADSHEETS);

    @Bean
    NetHttpTransport httpTransport() throws Exception {
        return GoogleNetHttpTransport.newTrustedTransport();
    }

    @Bean
    Credential googleCredential(NetHttpTransport transport, AgentProperties props) throws Exception {
        var google = props.google();
        try (var reader = new FileReader(google.credentialsFile())) {
            var secrets = GoogleClientSecrets.load(JSON, reader);
            var flow = new GoogleAuthorizationCodeFlow.Builder(transport, JSON, secrets, SCOPES)
                    .setDataStoreFactory(new FileDataStoreFactory(new File(google.tokensDir())))
                    .setAccessType("offline")
                    .build();
            var receiver = new LocalServerReceiver.Builder().setPort(8888).build();
            return new AuthorizationCodeInstalledApp(flow, receiver).authorize("user");
        }
    }

    @Bean
    Gmail gmail(NetHttpTransport transport, Credential credential) {
        return new Gmail.Builder(transport, JSON, credential).setApplicationName(APP_NAME).build();
    }

    @Bean
    Sheets sheets(NetHttpTransport transport, Credential credential) {
        return new Sheets.Builder(transport, JSON, credential).setApplicationName(APP_NAME).build();
    }
}
