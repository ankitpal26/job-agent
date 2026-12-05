package dev.jobagent.discovery;

import java.util.List;

/**
 * Plug in more sources by implementing this (Adzuna, SerpAPI Google Jobs, a company careers RSS...).
 * Do NOT implement one that scrapes LinkedIn or Naukri pages directly — both forbid it and
 * LinkedIn restricts accounts that do. Use their job-alert emails instead (AlertEmailSource).
 */
public interface JobSource {
    String name();
    boolean enabled();
    List<RawJob> fetch() throws Exception;
}
