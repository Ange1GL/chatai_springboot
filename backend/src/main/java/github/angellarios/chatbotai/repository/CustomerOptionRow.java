package github.angellarios.chatbotai.repository;

/** One row of {@link CustomerRepository#searchOptions}: just what a picker needs. */
public interface CustomerOptionRow {

    Long getId();

    String getName();

    String getWaNumber();
}
