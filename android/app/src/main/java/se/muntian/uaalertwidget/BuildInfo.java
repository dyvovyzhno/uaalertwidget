package se.muntian.uaalertwidget;

/** The source the app was built from: its git commit, which a GitHub release names too. */
final class BuildInfo {
    private BuildInfo() {
    }

    /** The commit as GitHub shortens it (7 characters), keeping a "-dirty" mark; null when unknown. */
    static String shortCommit(String commit) {
        if (commit == null || commit.isEmpty()) return null;
        int dash = commit.indexOf('-');
        String sha = dash < 0 ? commit : commit.substring(0, dash);
        String mark = dash < 0 ? "" : commit.substring(dash);
        return (sha.length() > 7 ? sha.substring(0, 7) : sha) + mark;
    }

    /** The commit's page on GitHub; null without a repository, or for a build with uncommitted changes. */
    static String commitUrl(String repo, String commit) {
        if (repo == null || repo.isEmpty() || commit == null || !commit.matches("[0-9a-f]{40}")) return null;
        return "https://github.com/" + repo + "/commit/" + commit;
    }
}
