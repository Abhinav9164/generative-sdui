export interface Image {
  base64: string
  type: string
  preview: string
}

export function readImage(file: File): Promise<Image> {
  if (!['image/png', 'image/jpeg'].includes(file.type) || file.size > 5 * 1024 * 1024) {
    return Promise.reject(new Error('Choose a PNG or JPEG up to 5 MB'))
  }
  return new Promise((resolve, reject) => {
    const reader = new FileReader()
    reader.onload = () => {
      const url = reader.result as string
      resolve({ base64: url.slice(url.indexOf(',') + 1), type: file.type, preview: url })
    }
    reader.onerror = () => reject(new Error('Could not read that file'))
    reader.readAsDataURL(file)
  })
}
