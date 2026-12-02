package pro.lurg.notes.data

/**
 * The phone editor now keeps one continuous Markdown document per note.
 *
 * `note_blocks` still exists because it is the encryption/sync projection used
 * by older clients and by the Wear OS app.  That projection must keep a blank
 * line between block-level elements, otherwise paragraphs collapse into one
 * another when the document is opened again.
 */
fun documentBlocksToMarkdown(blocks: List<DocumentBlock>): String =
  NotesRepository.blocksToMarkdown(blocks, separator = "\n\n").trimEnd()

/** Parses the single editor document back into the durable block projection. */
fun markdownToDocumentBlocks(markdown: String): List<DocumentBlock> =
  NotesRepository.markdownToBlocks(markdown)
