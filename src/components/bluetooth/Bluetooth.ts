/* eslint-disable no-undef */

import EventEmitter from "eventemitter3";
import { TConnectedStatus } from "./TConnectedStatus";

export const BLUETOOTH_SERVICE_UUID = "cc9e7b30-9834-488f-b762-aa62f5022dd4";
export const BLUETOOTH_CHARACTERISTIC_UUID = "cc9e7b31-9834-488f-b762-aa62f5022dd4";
export const BLUETOOTH_SIZE_MAX = 512;

export const BLUETOOTH_EVENT_CONNECTED = "Connected"; // Событие подключения
export const BLUETOOTH_EVENT_RECEIVE = "Receive"; // Событие входящих данных
export const BLUETOOTH_EVENT_SEND = "Send"; // Событие исходящих данных

/** CC4 diagnostic build. Manual version query only. No automatic reconnects. */
export class Bluetooth extends EventEmitter
{
	private device?: BluetoothDevice;
	private characteristic?: BluetoothRemoteGATTCharacteristic;
	private generation = 0;
	private busy = false;
	private ready = false;
	private received = 0;
	readonly counterReSendMax: number;

	constructor(counterReSendMax: number = 6)
	{
		super();
		this.counterReSendMax = counterReSendMax;
	}

	get connected(): boolean
	{
		return this.ready && !!this.device?.gatt?.connected;
	}

	private log(message: string): void
	{
		console.info("[PJCAN CC4]", message);
		this.emit("Diagnostic", message);
	}

	async requestBluetoothDevice(): Promise<BluetoothDevice>
	{
		if (!navigator.bluetooth) throw new Error("Web Bluetooth недоступен");
		return navigator.bluetooth.requestDevice({ filters: [{ services: [BLUETOOTH_SERVICE_UUID] }] });
	}

	async connect(): Promise<void>
	{
		if (this.busy || this.device) return;
		this.busy = true;
		const id = ++this.generation;
		try
		{
			this.log("Выбор PJCAN");
			const device = await this.requestBluetoothDevice();
			if (id === this.generation) await this.reconnect(device);
		}
		catch (error)
		{
			if (id === this.generation) this.finish(String(error), TConnectedStatus.NO_CONNECT);
		}
	}

	private async step<T>(id: number, label: string, run: () => Promise<T>): Promise<T>
	{
		if (id !== this.generation) throw new Error("Отменено");
		const start = performance.now();
		this.log("BEGIN " + label);
		let timer: number | undefined;
		const timeout = new Promise<never>((_, reject) =>
		{
			timer = window.setTimeout(() => reject(new Error("Тайм-аут " + label)), 15000);
		});
		try
		{
			const result = await Promise.race([run(), timeout]);
			if (id !== this.generation) throw new Error("Отменено");
			this.log("OK " + label + " · " + Math.round(performance.now() - start) + " мс");
			return result;
		}
		finally
		{
			window.clearTimeout(timer);
		}
	}

	async reconnect(device: BluetoothDevice): Promise<void>
	{
		if (this.device) return;
		const id = ++this.generation;
		this.device = device;
		this.busy = true;
		this.received = 0;
		device.addEventListener("gattserverdisconnected", this.lost);
		window.addEventListener("pagehide", this.closePage);
		try
		{
			const gatt = device.gatt;
			if (!gatt) throw new Error("GATT недоступен");
			const server = await this.step(id, "GATT", async () =>
			{
				const result = await gatt.connect();
				if (id !== this.generation && this.device?.gatt !== gatt) gatt.disconnect();
				return result;
			});
			const service = await this.step(id, "Service " + BLUETOOTH_SERVICE_UUID,
				() => server.getPrimaryService(BLUETOOTH_SERVICE_UUID));
			const ch = await this.step(id, "Characteristic " + BLUETOOTH_CHARACTERISTIC_UUID,
				() => service.getCharacteristic(BLUETOOTH_CHARACTERISTIC_UUID));
			if (id !== this.generation) return;
			this.characteristic = ch;
			ch.addEventListener("characteristicvaluechanged", this.receive);
			const p = ch.properties;
			this.log("GATT properties " + JSON.stringify({
				read: p.read,
				write: p.write,
				writeWithoutResponse: p.writeWithoutResponse,
				notify: p.notify,
				indicate: p.indicate
			}));
			this.log("Доступные методы " + this.methods.join(", "));
			if (!this.deferSubscription) await this.subscribe();
			if (id !== this.generation) return;
			this.ready = true;
			if (!this.subscribed) this.log("Подписка отложена до завершения TX");
			this.emit(BLUETOOTH_EVENT_CONNECTED, TConnectedStatus.CONNECT);
		}
		catch (error)
		{
			if (id === this.generation) this.finish(String(error), TConnectedStatus.NO_CONNECT);
		}
	}

	private readonly receive = (event: Event): void =>
	{
		if (event.target !== this.characteristic) return;
		const value = this.characteristic?.value;
		if (!value?.byteLength) return;
		const bytes = new Uint8Array(value.buffer, value.byteOffset, value.byteLength);
		this.log("RX " + (++this.received) + " · " +
			Array.from(bytes, byte => byte.toString(16).padStart(2, "0")).join(" "));
		this.emit(BLUETOOTH_EVENT_RECEIVE, value);
	};

	private readonly lost = (): void => this.finish("Связь потеряна", TConnectedStatus.DISCONNECT);
	private readonly closePage = (): void => this.disconnect();

	private finish(reason: string, status: TConnectedStatus): void
	{
		this.generation++;
		this.ready = false;
		this.subscribed = false;
		this.busy = false;
		const device = this.device;
		this.device = undefined;
		this.characteristic?.removeEventListener("characteristicvaluechanged", this.receive);
		this.characteristic = undefined;
		window.removeEventListener("pagehide", this.closePage);
		device?.removeEventListener("gattserverdisconnected", this.lost);
		try
		{
			device?.gatt?.disconnect();
		}
		catch (error)
		{
			this.log("disconnect " + String(error));
		}
		this.log(reason);
		this.emit(BLUETOOTH_EVENT_CONNECTED, status);
	}

	disconnect(): void
	{
		if (this.busy || this.device) this.finish("Отключено", TConnectedStatus.DISCONNECT);
	}

	deferSubscription = false;
	subscribed = false;

	async subscribe(): Promise<void>
	{
		const ch = this.characteristic;
		const id = this.generation;
		if (!ch || this.subscribed) return;
		await this.step(id, "startNotifications", () => ch.startNotifications());
		if (id !== this.generation) return;
		this.subscribed = true;
		this.log("Подписка активна");
	}

	get methods(): string[]
	{
		const ch = this.characteristic;
		const methods: string[] = [];
		if (!ch) return methods;
		if (ch.properties.write && typeof ch.writeValue === "function") methods.push("writeValue");
		if (ch.properties.write && typeof ch.writeValueWithResponse === "function")
		{
			methods.push("writeValueWithResponse");
		}
		if (ch.properties.writeWithoutResponse && typeof ch.writeValueWithoutResponse === "function")
		{
			methods.push("writeValueWithoutResponse");
		}
		return methods;
	}

	/** PJ82 Version.get(true). No arbitrary data, fallback methods or retries. */
	async requestVersion(method: string = "writeValue"): Promise<void>
	{
		const ch = this.characteristic;
		if (!this.connected || !ch || !this.methods.includes(method)) throw new Error("Метод недоступен");
		const packet = new Uint8Array([0, 0, 0]);
		switch (method)
		{
			case "writeValue":
				return ch.writeValue(packet);
			case "writeValueWithResponse":
				return ch.writeValueWithResponse(packet);
			case "writeValueWithoutResponse":
				return ch.writeValueWithoutResponse(packet);
			default:
				throw new Error("Метод недоступен");
		}
	}

	/** Deliberately reject even the app's startup queries in this diagnostic branch. */
	send(data: DataView | undefined): Promise<void>
	{
		this.log("TX заблокирован · " + (data?.byteLength ?? 0) + " байт");
		return Promise.reject(new Error("CC4 diagnostic mode"));
	}
}
