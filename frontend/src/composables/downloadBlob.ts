/**
 * Salva un Blob come file. Le richieste passano dall'istanza axios autenticata,
 * quindi non si può usare un semplice link al backend: il blob viene
 * materializzato in un object URL e rilasciato subito dopo per non trattenere
 * memoria.
 */
export function downloadBlob(blob: Blob, filename: string): void {
    const url = URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = filename;
    document.body.appendChild(link);
    link.click();
    link.remove();
    URL.revokeObjectURL(url);
}
